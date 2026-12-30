package dev.jbrio.lightmaps.backend

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import app.organicmaps.sdk.Map
import app.organicmaps.sdk.MapController
import app.organicmaps.sdk.MapRenderingListener
import app.organicmaps.sdk.MapView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hosts the shared MapView in a container with a native attribution overlay.
 * The overlay stays above the SurfaceView in the Android view hierarchy.
 */
fun mapHostContainer(viewContext: Context): FrameLayout {
    val container = FrameLayout(viewContext).apply {
        setBackgroundColor(Color.BLACK)
    }
    val density = viewContext.resources.displayMetrics.density
    val attribution = TextView(viewContext).apply {
        text = viewContext.getString(R.string.maps_attribution)
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
        setLineSpacing(0f, 0.95f)
        setBackgroundColor(Color.argb(150, 0, 0, 0))
        setPadding((6 * density).toInt(), (2 * density).toInt(), (6 * density).toInt(), (2 * density).toInt())
    }
    container.addView(
        attribution,
        FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START,
        ).apply {
            setMargins((8 * density).toInt(), 0, 0, (6 * density).toInt())
        },
    )
    OrganicMapHostHolder.attachWhenReady(container)
    return container
}

/**
 * Adds [mapView] behind an already laid-out container at its real size. This
 * keeps the first SurfaceView surface at the final viewport instead of
 * creating a tiny surface and immediately resizing it (a visible reinit on the
 * phone and in the projected stream).
 */
internal fun attachMapViewWhenLaidOut(container: FrameLayout, mapView: MapView) {
    fun attach() {
        if (mapView.parent === container) return
        if (!container.isAttachedToWindow || container.width <= 0 || container.height <= 0) return
        val width = container.width
        val height = container.height
        (mapView.parent as? ViewGroup)?.removeView(mapView)
        mapView.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        mapView.layout(0, 0, width, height)
        container.addView(
            mapView,
            0,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }
    if (container.isAttachedToWindow && container.width > 0 && container.height > 0) {
        attach()
    } else {
        container.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                view: View,
                left: Int,
                top: Int,
                right: Int,
                bottom: Int,
                oldLeft: Int,
                oldTop: Int,
                oldRight: Int,
                oldBottom: Int,
            ) {
                if (view.width > 0 && view.height > 0 && view.isAttachedToWindow) {
                    view.removeOnLayoutChangeListener(this)
                    view.post { attach() }
                }
            }
        })
    }
}

/**
 * Owns one Organic Maps [MapView] and binds it to the Host lifecycle for the
 * Compose `AndroidView` that displays it. Creating the host is only valid after
 * [OrganicMapsBackend.state] reports `backendReady`.
 */
class OrganicMapHost(context: Context, private val onGraphicsError: (String) -> Unit = {}) {
    private val owner = HostLifecycleOwner()
    private val destroyed = AtomicBoolean(false)
    private val controller: MapController

    val view: MapView

    init {
        val appContext = context.applicationContext
        OrganicMapsBackend.prepareMapStyle()
        val maps = requireNotNull(OrganicMapsBackend.organicMapsInstance()) {
            "OrganicMapHost created before the maps backend was ready"
        }
        view = MapView(appContext)
        controller = MapController(
            view,
            maps.locationHelper,
            object : MapRenderingListener {
                override fun onRenderingCreated() {
                    OrganicMapsBackend.onRendererCreated()
                }

                override fun onRenderingRestored() = Unit

                override fun onRenderingInitializationFinished() {
                    OrganicMapsBackend.onRendererInitialized()
                }
            },
            {
                onGraphicsError("This phone's graphics could not display the map")
            },
            false,
        )
        owner.addObserver(controller)
        owner.moveToResumed()
        // The native ruler/copyright widget is hidden; Maps draws its own
        // Directions-style attribution overlay in a consistent corner.
        controller.updateBottomWidgetsOffset(10_000, 0)
        // The Organic Maps engine is process-wide. When a new host is created
        // after an Activity recreation or permission screen, the engine already
        // exists and MapView takes its "attach to existing engine" path, which
        // does not repeat onRenderingCreated. Mark the renderer ready here too.
        if (Map.isEngineCreated()) {
            OrganicMapsBackend.onRendererCreated()
        }
    }

    /** Releases the rendering callbacks. Safe to call more than once. */
    fun destroy() {
        if (!destroyed.compareAndSet(false, true)) return
        runCatching { owner.destroy() }
    }

    /** Removes the MapView from its window so ownership of the engine surface can move. */
    fun detachFromWindow() {
        (view.parent as? ViewGroup)?.removeView(view)
    }

    private class HostLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry

        fun addObserver(observer: LifecycleObserver) {
            registry.addObserver(observer)
        }

        fun moveToResumed() {
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }
}

/**
 * Keeps one [OrganicMapHost] for the life of the process, using the application
 * context. Compose's AndroidView is disposed while the Light tool is paused
 * (for example while Light's full-screen keyboard is open) and the Activity may
 * be recreated; reusing the same MapView avoids attaching a second Organic Maps
 * Map instance to the same process-wide engine and losing the rendered surface.
 */
object OrganicMapHostHolder {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var host: OrganicMapHost? = null
    private var pendingContainer: FrameLayout? = null
    private var waitingSurface: SurfaceHolder? = null

    /** Waits until [container] is laid out, then attaches the shared map view. Main thread only. */
    @Synchronized
    fun attachWhenReady(container: FrameLayout) {
        if (container.isAttachedToWindow && container.width > 0 && container.height > 0) {
            attach(container)
            return
        }
        container.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                view: View,
                left: Int,
                top: Int,
                right: Int,
                bottom: Int,
                oldLeft: Int,
                oldTop: Int,
                oldRight: Int,
                oldBottom: Int,
            ) {
                if (view.width > 0 && view.height > 0 && view.isAttachedToWindow) {
                    view.removeOnLayoutChangeListener(this)
                    view.post { attachWhenReady(container) }
                }
            }
        })
    }

    /**
     * Moves the single MapView into [container]. When the previous surface is
     * still alive, wait for its surfaceDestroyed callback before attaching the
     * new one so the GPU never sees overlapping swap chains (Adreno resource
     * deadlocks otherwise).
     */
    private fun attach(container: FrameLayout) {
        if (!container.isAttachedToWindow || container.width <= 0 || container.height <= 0) return
        val existing = host
        if (existing == null) {
            val created = OrganicMapHost(container.context.applicationContext) { message ->
                OrganicMapsBackend.postNotice(message)
            }
            host = created
            placeView(container, created.view)
            return
        }
        val view = existing.view
        if (view.parent === container) return
        if (waitingSurface != null) {
            pendingContainer = container
            return
        }
        val surfaceHolder = view.holder
        if (surfaceHolder.surface?.isValid == true) {
            pendingContainer = container
            waitingSurface = surfaceHolder
            val callback = object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) = Unit
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    runCatching { holder.removeCallback(this) }
                    synchronized(this@OrganicMapHostHolder) {
                        if (waitingSurface !== holder) return
                        waitingSurface = null
                    }
                    mainHandler.post { finishPendingAttach(view) }
                }
            }
            surfaceHolder.addCallback(callback)
            (view.parent as? ViewGroup)?.removeView(view)
            return
        }
        (view.parent as? ViewGroup)?.removeView(view)
        placeView(container, view)
    }

    private fun finishPendingAttach(view: MapView) {
        val target = synchronized(this) {
            val pending = pendingContainer
            pendingContainer = null
            pending
        } ?: return
        if (!target.isAttachedToWindow) return
        attachWhenReady(target)
    }

    private fun placeView(container: FrameLayout, view: MapView) {
        if (view.parent === container) return
        (view.parent as? ViewGroup)?.removeView(view)
        val width = container.width
        val height = container.height
        if (width <= 0 || height <= 0) {
            attachWhenReady(container)
            return
        }
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
        container.addView(
            view,
            0,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    /**
     * Detaches the phone MapView before the car projector attaches its own
     * surface. The shared native engine only has one surface; leaving the phone
     * view in a window lets its later surface destruction detach the car map.
     */
    @Synchronized
    fun detachForProjection() {
        pendingContainer = null
        host?.detachFromWindow()
    }
}

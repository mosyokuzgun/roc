package com.roc.ui

import android.content.Context
import android.view.Gravity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection

/** Anahtarsız vektör harita stilleri (OpenFreeMap). */
private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/positron"
private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"

/** Haritanın hazır hali: harita + yüklenmiş stil. */
class MapHandle(val map: MapLibreMap, val style: Style, val dark: Boolean)

private fun ensureMapLibre(ctx: Context) {
    MapLibre.getInstance(ctx.applicationContext)
}

/**
 * MapLibre haritası. İki parmakla döndürülebilir; döndürülünce pusula çıkar ve
 * dokununca kuzeye döner (MapLibre'nin kendi pusulası).
 *
 * onReady: stil her yüklendiğinde (ilk açılış, tema değişimi) bir kez çağrılır; katmanları burada kur.
 * update: veri değiştikçe çağrılır.
 */
@Composable
fun LibreMap(
    modifier: Modifier = Modifier,
    attributionBottom: Dp = 4.dp,
    compassTop: Dp = 12.dp,
    onReady: (MapHandle) -> Unit = {},
    onClick: (MapHandle, LatLng) -> Boolean = { _, _ -> false },
    onLongClick: (MapHandle, LatLng) -> Boolean = { _, _ -> false },
    update: (MapHandle) -> Unit,
) {
    val ctx = LocalContext.current
    val dark = isSystemInDarkTheme()
    val density = LocalDensity.current
    val readyCb by rememberUpdatedState(onReady)
    val clickCb by rememberUpdatedState(onClick)
    val longCb by rememberUpdatedState(onLongClick)
    var handle by remember { mutableStateOf<MapHandle?>(null) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    // Harita kapatıldıktan sonra gelen geri çağrıları yok say (aksi halde yerel kodda çöker)
    val alive = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    val styleFailed = remember { mutableStateOf(false) }

    val mapView = remember {
        ensureMapLibre(ctx)
        // TextureView modu: Compose içinde sıradan bir görünüm gibi davranır (siyah ekran/üst üste binme olmaz)
        MapView(ctx, MapLibreMapOptions.createFromAttributes(ctx).textureMode(true)
            .foregroundLoadColor(if (dark) 0xFF1A1D24.toInt() else 0xFFEEF0F5.toInt())).apply {
            setBackgroundColor(if (dark) 0xFF1A1D24.toInt() else 0xFFEEF0F5.toInt())
            onCreate(null)
            // Harita sunucusuna ulaşılamazsa: sade bir zemin stiliyle devam (rota ve duraklar yine çizilir)
            addOnDidFailLoadingMapListener { if (alive.get()) styleFailed.value = true }
            getMapAsync { m ->
                if (!alive.get()) return@getMapAsync
                map = m
                m.uiSettings.apply {
                    isTiltGesturesEnabled = false
                    isLogoEnabled = false
                    isCompassEnabled = true
                    compassGravity = Gravity.TOP or Gravity.START
                    isAttributionEnabled = true
                    attributionGravity = Gravity.BOTTOM or Gravity.END
                }
                m.cameraPosition = CameraPosition.Builder().target(LatLng(39.0, 35.0)).zoom(5.0).build()
                m.addOnMapClickListener { p -> if (alive.get()) handle?.let { clickCb(it, p) } ?: false else false }
                m.addOnMapLongClickListener { p -> if (alive.get()) handle?.let { longCb(it, p) } ?: false else false }
            }
        }
    }

    // Stil (açık/koyu) yükle; tema değişince yeniden
    val m = map
    val failed = styleFailed.value
    DisposableEffect(m, dark, failed) {
        if (m != null && (!failed || handle == null)) {
            handle = null
            val bg = if (dark) "#1A1D24" else "#EEF0F5"
            val b = if (failed) Style.Builder().fromJson("{\"version\":8,\"sources\":{},\"layers\":[{\"id\":\"bg\",\"type\":\"background\",\"paint\":{\"background-color\":\"$bg\"}}]}")
                else Style.Builder().fromUri(if (dark) STYLE_DARK else STYLE_LIGHT)
            m.setStyle(b) { st ->
                if (!alive.get() || !st.isFullyLoaded) return@setStyle
                val h = MapHandle(m, st, dark)
                try { readyCb(h) } catch (e: Exception) { com.roc.CrashLog.record(ctx, "Harita katmanları kurulamadı", e) }
                handle = h
            }
        }
        onDispose {}
    }
    // Pusula ve telif düğmesinin yerleri
    m?.uiSettings?.apply {
        with(density) {
            setCompassMargins(12.dp.roundToPx(), compassTop.roundToPx(), 0, 0)
            setAttributionMargins(0, 0, 8.dp.roundToPx(), attributionBottom.roundToPx())
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            alive.set(false)
            handle = null
            lifecycle.removeObserver(obs)
            mapView.onPause(); mapView.onStop(); mapView.onDestroy()
        }
    }

    androidx.compose.foundation.layout.Box(modifier.clipToBounds()) {
    AndroidView(
        factory = { mapView },
        modifier = Modifier.matchParentSize(),
        update = {
            val h = handle
            if (h != null && alive.get() && h.style.isFullyLoaded) {
                try { update(h) } catch (e: Exception) { com.roc.CrashLog.record(ctx, "Harita güncellenemedi", e) }
            }
        }
    )
    if (handle == null) androidx.compose.material3.LinearProgressIndicator(
        Modifier.align(androidx.compose.ui.Alignment.TopCenter).fillMaxWidth().height(2.dp))
    }
}

// ---------- Yardımcılar ----------

/** GeoJSON kaynağını oluşturur ya da verisini günceller. */
fun Style.setData(id: String, fc: FeatureCollection) {
    val src = getSourceAs<GeoJsonSource>(id)
    if (src != null) src.setGeoJson(fc) else addSource(GeoJsonSource(id, fc))
}

fun emptyFc(): FeatureCollection = FeatureCollection.fromFeatures(emptyList<Feature>())

/** Noktaları kapsayacak şekilde kamerayı ayarla. */
fun MapLibreMap.fitTo(lats: List<Double>, lons: List<Double>, padPx: Int, animate: Boolean = false, bottomPx: Int = padPx, topPx: Int = padPx) {
    if (lats.isEmpty()) return
    val update = if (lats.max() - lats.min() < 0.002 && lons.max() - lons.min() < 0.002) {
        CameraUpdateFactory.newLatLngZoom(LatLng(lats.average(), lons.average()), 16.0)
    } else {
        val b = LatLngBounds.Builder()
            .include(LatLng(lats.max(), lons.max()))
            .include(LatLng(lats.min(), lons.min()))
            .build()
        CameraUpdateFactory.newLatLngBounds(b, padPx, topPx, padPx, bottomPx)
    }
    if (animate) animateCamera(update, 500) else moveCamera(update)
    if (cameraPosition.zoom > 17.0) moveCamera(CameraUpdateFactory.zoomTo(17.0))
}

fun MapLibreMap.focus(lat: Double, lon: Double, zoom: Double? = null) {
    val z = zoom ?: maxOf(cameraPosition.zoom, 15.0)
    animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), z), 500)
}

fun MapLibreMap.isVisible(lat: Double, lon: Double): Boolean =
    projection.visibleRegion.latLngBounds.contains(LatLng(lat, lon))

/** Compose rengini MapLibre'nin anladığı "#rrggbb" biçimine çevir. */
fun hex(argb: Int): String = String.format("#%06X", argb and 0xFFFFFF)

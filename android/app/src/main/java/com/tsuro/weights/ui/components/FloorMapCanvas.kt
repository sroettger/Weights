package com.tsuro.weights.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsuro.weights.domain.FloorCatalog
import com.tsuro.weights.domain.PointMeters
import com.tsuro.weights.model.FloorOverride
import com.tsuro.weights.ui.theme.LocalDeckColors
import kotlin.math.hypot

@Composable
fun ManeggFloorMapCanvas(
    activeStationId: String?,
    previousStationId: String? = null,
    partnerStationId: String? = null,
    busyStationIds: Set<String> = emptySet(),
    selectedStationId: String? = activeStationId,
    recommendedStationIds: Set<String> = emptySet(),
    inPlanStationIds: Set<String> = emptySet(),
    dimmedStationIds: Set<String> = emptySet(),
    previewWalkToStationId: String? = null,
    floorOverrides: Map<String, FloorOverride> = emptyMap(),
    editMode: Boolean = false,
    onSelectStation: (String) -> Unit = {},
    onDragStationMeters: (String, Double, Double) -> Unit = { _, _, _ -> },
    onDragEnd: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val c = LocalDeckColors.current
    val textMeasurer = rememberTextMeasurer()
    val dims = FloorCatalog.FLOOR_DIMS
    var draggingId by remember { mutableStateOf<String?>(null) }
    val latestOverrides by rememberUpdatedState(floorOverrides)
    val latestDimmed by rememberUpdatedState(dimmedStationIds)
    val latestOnSelect by rememberUpdatedState(onSelectStation)
    val latestOnDrag by rememberUpdatedState(onDragStationMeters)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val orderedMachines = remember(selectedStationId, activeStationId, recommendedStationIds, dimmedStationIds) {
        FloorCatalog.GYM_MACHINES.sortedBy { m ->
            when {
                m.id == selectedStationId -> 4
                m.id == activeStationId -> 3
                m.id in recommendedStationIds -> 2
                m.id !in dimmedStationIds -> 1
                else -> 0
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio((dims.width / dims.height).toFloat())
            .clip(RoundedCornerShape(14.dp))
            .background(if (c.isDark) Color(0xFF0A0E12) else Color(0xFFE9E7DF))
            .border(1.dp, c.borderStrong, RoundedCornerShape(14.dp)),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { tap ->
                        val scaleX = size.width / dims.width.toFloat()
                        val scaleY = size.height / dims.height.toFloat()
                        val mx = tap.x / scaleX
                        val my = tap.y / scaleY
                        val overrides = latestOverrides
                        val dimmed = latestDimmed
                        val candidates = FloorCatalog.GYM_MACHINES.filter { it.id !in dimmed }
                        val pool = candidates.ifEmpty { FloorCatalog.GYM_MACHINES }
                        val hit = pool.minByOrNull { m ->
                            val pos = FloorCatalog.getEffectivePos(m.id, overrides)
                            hypot(pos.x - mx, pos.y - my)
                        }
                        if (hit != null) {
                            val pos = FloorCatalog.getEffectivePos(hit.id, overrides)
                            if (hypot(pos.x - mx, pos.y - my) <= 2.2) {
                                latestOnSelect(hit.id)
                            }
                        }
                    }
                }
                .then(
                    if (editMode) {
                        Modifier.pointerInput(editMode) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    val sx = size.width / dims.width.toFloat()
                                    val sy = size.height / dims.height.toFloat()
                                    val mx = start.x / sx
                                    val my = start.y / sy
                                    val overrides = latestOverrides
                                    val hit = FloorCatalog.GYM_MACHINES.minByOrNull { m ->
                                        val p = FloorCatalog.getEffectivePos(m.id, overrides)
                                        hypot(p.x - mx, p.y - my)
                                    }
                                    if (hit != null) {
                                        val p = FloorCatalog.getEffectivePos(hit.id, overrides)
                                        if (hypot(p.x - mx, p.y - my) <= 2.2) {
                                            draggingId = hit.id
                                            latestOnSelect(hit.id)
                                        }
                                    }
                                },
                                onDrag = { change, _ ->
                                    // Always consume drags inside the map in editMode so the bottom sheet never swipe-dismisses mid-drag
                                    change.consume()
                                    val id = draggingId ?: return@detectDragGestures
                                    val sx = size.width / dims.width.toFloat()
                                    val sy = size.height / dims.height.toFloat()
                                    latestOnDrag(
                                        id,
                                        (change.position.x / sx).toDouble(),
                                        (change.position.y / sy).toDouble(),
                                    )
                                },
                                onDragEnd = {
                                    val hadDrag = draggingId != null
                                    draggingId = null
                                    if (hadDrag) latestOnDragEnd()
                                },
                                onDragCancel = {
                                    val hadDrag = draggingId != null
                                    draggingId = null
                                    if (hadDrag) latestOnDragEnd()
                                },
                            )
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            val sx = size.width / dims.width.toFloat()
            val sy = size.height / dims.height.toFloat()
            fun pt(xm: Double, ym: Double) = Offset((xm * sx).toFloat(), (ym * sy).toFloat())

            // 1. U-Shaped Building Footprint Polygon around Central Concrete Core (x=9.4..19.4, y=0.8..12.1)
            val floorPath = Path().apply {
                val o0 = pt(0.8, 0.8)
                moveTo(o0.x, o0.y)
                lineTo(pt(10.4, 0.8).x, pt(10.4, 0.8).y)
                lineTo(pt(10.4, 8.4).x, pt(10.4, 8.4).y)
                lineTo(pt(9.4, 8.4).x, pt(9.4, 8.4).y)
                lineTo(pt(9.4, 12.1).x, pt(9.4, 12.1).y)
                lineTo(pt(19.4, 12.1).x, pt(19.4, 12.1).y)
                lineTo(pt(19.4, 0.8).x, pt(19.4, 0.8).y)
                lineTo(pt(27.2, 0.8).x, pt(27.2, 0.8).y)
                lineTo(pt(27.2, 17.2).x, pt(27.2, 17.2).y)
                lineTo(pt(0.8, 17.2).x, pt(0.8, 17.2).y)
                close()
            }
            drawPath(
                path = floorPath,
                color = if (c.isDark) Color(0xFF141B23) else Color(0xFFFBFBF8),
            )
            drawPath(
                path = floorPath,
                color = if (c.isDark) Color(0xFF334155) else Color(0xFF94A3B8),
                style = Stroke(width = 2.dp.toPx()),
            )

            // Central Raw-Concrete Core label
            val coreTopLeft = pt(10.6, 5.2)
            drawText(
                textMeasurer = textMeasurer,
                text = "MANEGG MOTION · CORE",
                topLeft = coreTopLeft,
                style = TextStyle(
                    color = c.textMuted.copy(alpha = 0.45f),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace,
                ),
            )

            // 2. Zone subtle overlays & codes
            for (zone in FloorCatalog.FLOOR_ZONES) {
                val tl = pt(zone.x, zone.y)
                drawRoundRect(
                    color = c.accent.copy(alpha = 0.035f),
                    topLeft = tl,
                    size = Size((zone.w * sx).toFloat(), (zone.h * sy).toFloat()),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                )
                drawText(
                    textMeasurer = textMeasurer,
                    text = zone.code,
                    topLeft = Offset(tl.x + 3.dp.toPx(), tl.y + 2.dp.toPx()),
                    style = TextStyle(
                        color = c.textMuted.copy(alpha = 0.55f),
                        fontSize = 7.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                )
            }

            // 3. Background Architectural Fixtures (Racks, benches, extra cardio machines)
            val fixtureFill = if (c.isDark) Color(0xFF1D2631) else Color(0xFFE5E3DA)
            for (fx in FloorCatalog.FLOOR_FIXTURES) {
                drawRoundRect(
                    color = fixtureFill,
                    topLeft = pt(fx.x, fx.y),
                    size = Size((fx.w * sx).toFloat(), (fx.h * sy).toFloat()),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }

            // 4. Structural Concrete Pillars
            val pillarColor = if (c.isDark) Color(0xFF384554) else Color(0xFF9AA3AE)
            for (pl in FloorCatalog.FLOOR_PILLARS) {
                drawRect(
                    color = pillarColor,
                    topLeft = pt(pl.x, pl.y),
                    size = Size((pl.w * sx).toFloat(), (pl.h * sy).toFloat()),
                )
            }

            // 5. U-Corridor Walk Route between previousStationId -> activeStationId (or activeStationId -> previewWalkToStationId)
            val routeFrom = if (!previewWalkToStationId.isNullOrBlank()) activeStationId else previousStationId
            val routeTo = if (!previewWalkToStationId.isNullOrBlank()) previewWalkToStationId else activeStationId
            val routeColor = if (!previewWalkToStationId.isNullOrBlank()) c.warning else c.accent
            if (!routeFrom.isNullOrBlank() && !routeTo.isNullOrBlank() && routeFrom != routeTo) {
                val pFrom = FloorCatalog.getEffectivePos(routeFrom, floorOverrides)
                val pTo = FloorCatalog.getEffectivePos(routeTo, floorOverrides)
                val waypoints: List<PointMeters> = FloorCatalog.buildCorridorWaypoints(pFrom, pTo)
                if (waypoints.size >= 2) {
                    val walkPath = Path().apply {
                        val first = pt(waypoints[0].x, waypoints[0].y)
                        moveTo(first.x, first.y)
                        for (i in 1 until waypoints.size) {
                            val nxt = pt(waypoints[i].x, waypoints[i].y)
                            lineTo(nxt.x, nxt.y)
                        }
                    }
                    drawPath(
                        path = walkPath,
                        color = routeColor,
                        style = Stroke(
                            width = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f),
                        ),
                    )
                }
            }

            // 6. All Calibrated Gym Stations (Z-ordered so current, selected & recommended render cleanly on top)
            for (m in orderedMachines) {
                val pos = FloorCatalog.getEffectivePos(m.id, floorOverrides)
                val center = pt(pos.x, pos.y)
                val isCurrent = m.id == activeStationId
                val isSelected = m.id == selectedStationId
                val isPartner = m.id == partnerStationId
                val isBusy = busyStationIds.contains(m.id)
                val isRecommended = m.id in recommendedStationIds
                val isInPlan = m.id in inPlanStationIds
                val isDimmed = m.id in dimmedStationIds && !isCurrent && !isSelected

                val pinColor = when {
                    isSelected && !isCurrent -> c.warning
                    isCurrent -> c.accent
                    isRecommended -> c.success
                    isPartner -> c.teal
                    isBusy -> c.warning
                    isDimmed -> (if (c.isDark) Color(0xFF334155) else Color(0xFFCBD5E1)).copy(alpha = 0.4f)
                    m.loadType == "cardio" -> c.teal.copy(alpha = 0.7f)
                    else -> if (c.isDark) Color(0xFF64748B) else Color(0xFF64748B)
                }

                if (isCurrent || isSelected || isRecommended) {
                    drawCircle(
                        color = pinColor.copy(alpha = if (isCurrent || isSelected) 0.28f else 0.18f),
                        radius = if (isCurrent || isSelected) 11.dp.toPx() else 8.5.dp.toPx(),
                        center = center,
                    )
                }
                if (isInPlan && !isCurrent && !isSelected && !isDimmed) {
                    drawCircle(
                        color = c.teal,
                        radius = 6.2.dp.toPx(),
                        center = center,
                        style = Stroke(width = 1.4.dp.toPx()),
                    )
                }
                drawCircle(
                    color = pinColor,
                    radius = when {
                        isCurrent || isSelected -> 6.dp.toPx()
                        isRecommended -> 5.dp.toPx()
                        isDimmed -> 3.dp.toPx()
                        else -> 4.2.dp.toPx()
                    },
                    center = center,
                )
                if (isCurrent || isSelected || isPartner) {
                    val labelLayout = textMeasurer.measure(
                        text = m.shortName,
                        style = TextStyle(
                            color = c.text,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.ExtraBold,
                        ),
                    )
                    val lx = (center.x - labelLayout.size.width / 2f).coerceIn(4f, size.width - labelLayout.size.width - 4f)
                    val ly = (center.y - 17.dp.toPx()).coerceAtLeast(2f)
                    drawRoundRect(
                        color = c.bg.copy(alpha = 0.88f),
                        topLeft = Offset(lx - 3.dp.toPx(), ly - 1.dp.toPx()),
                        size = Size(labelLayout.size.width + 6.dp.toPx(), labelLayout.size.height + 2.dp.toPx()),
                        cornerRadius = CornerRadius(4.dp.toPx()),
                    )
                    drawText(labelLayout, topLeft = Offset(lx, ly))
                }
            }
        }
    }
}

/**
 * Biomechanical Force-Vector & Pivot Alignment Canvas for the Station Setup sheet.
 */
@Composable
fun FormPostureDiagramCanvas(
    pattern: String,
    modifier: Modifier = Modifier,
) {
    val c = LocalDeckColors.current
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(108.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.surface2)
            .border(1.dp, c.border, RoundedCornerShape(12.dp)),
    ) {
        val w = size.width
        val h = size.height
        val benchColor = c.textMuted.copy(alpha = 0.45f)
        val bodyColor = c.text
        val forceColor = c.accent
        val pivotColor = c.warning

        // Machine seat / backrest schematic
        when (pattern) {
            "squat" -> {
                drawLine(benchColor, Offset(w * 0.25f, h * 0.30f), Offset(w * 0.36f, h * 0.72f), strokeWidth = 10f, cap = StrokeCap.Round)
                drawLine(benchColor, Offset(w * 0.36f, h * 0.72f), Offset(w * 0.50f, h * 0.68f), strokeWidth = 10f, cap = StrokeCap.Round)
                drawLine(benchColor, Offset(w * 0.72f, h * 0.26f), Offset(w * 0.78f, h * 0.74f), strokeWidth = 12f, cap = StrokeCap.Round)
                // Torso + thigh + shin (~90 deg knee)
                drawCircle(bodyColor, radius = 9f, center = Offset(w * 0.27f, h * 0.22f))
                drawLine(bodyColor, Offset(w * 0.29f, h * 0.30f), Offset(w * 0.39f, h * 0.68f), strokeWidth = 7f, cap = StrokeCap.Round)
                drawLine(bodyColor, Offset(w * 0.39f, h * 0.68f), Offset(w * 0.56f, h * 0.44f), strokeWidth = 7f, cap = StrokeCap.Round)
                drawLine(bodyColor, Offset(w * 0.56f, h * 0.44f), Offset(w * 0.74f, h * 0.52f), strokeWidth = 7f, cap = StrokeCap.Round)
                drawCircle(pivotColor, radius = 6f, center = Offset(w * 0.56f, h * 0.44f))
                // Force arrow
                drawLine(forceColor, Offset(w * 0.60f, h * 0.50f), Offset(w * 0.84f, h * 0.40f), strokeWidth = 6f, cap = StrokeCap.Round)
            }
            "pull" -> {
                drawLine(benchColor, Offset(w * 0.42f, h * 0.78f), Offset(w * 0.58f, h * 0.78f), strokeWidth = 10f, cap = StrokeCap.Round)
                drawCircle(bodyColor, radius = 9f, center = Offset(w * 0.47f, h * 0.34f))
                drawLine(bodyColor, Offset(w * 0.48f, h * 0.43f), Offset(w * 0.52f, h * 0.75f), strokeWidth = 7f, cap = StrokeCap.Round)
                drawLine(bodyColor, Offset(w * 0.48f, h * 0.45f), Offset(w * 0.56f, h * 0.18f), strokeWidth = 6f, cap = StrokeCap.Round)
                drawCircle(pivotColor, radius = 6f, center = Offset(w * 0.48f, h * 0.45f))
                // Downward scapular + elbow drive vector
                drawLine(forceColor, Offset(w * 0.66f, h * 0.20f), Offset(w * 0.62f, h * 0.66f), strokeWidth = 6f, cap = StrokeCap.Round)
            }
            "row" -> {
                drawLine(benchColor, Offset(w * 0.30f, h * 0.76f), Offset(w * 0.52f, h * 0.76f), strokeWidth = 10f, cap = StrokeCap.Round)
                drawCircle(bodyColor, radius = 9f, center = Offset(w * 0.38f, h * 0.28f))
                drawLine(bodyColor, Offset(w * 0.38f, h * 0.38f), Offset(w * 0.38f, h * 0.74f), strokeWidth = 7f, cap = StrokeCap.Round)
                drawLine(bodyColor, Offset(w * 0.38f, h * 0.48f), Offset(w * 0.64f, h * 0.48f), strokeWidth = 6f, cap = StrokeCap.Round)
                drawCircle(pivotColor, radius = 6f, center = Offset(w * 0.38f, h * 0.48f))
                drawLine(forceColor, Offset(w * 0.75f, h * 0.48f), Offset(w * 0.46f, h * 0.54f), strokeWidth = 6f, cap = StrokeCap.Round)
            }
            "hinge" -> {
                drawLine(benchColor, Offset(w * 0.22f, h * 0.56f), Offset(w * 0.38f, h * 0.56f), strokeWidth = 12f, cap = StrokeCap.Round)
                drawCircle(bodyColor, radius = 9f, center = Offset(w * 0.25f, h * 0.44f))
                drawLine(bodyColor, Offset(w * 0.30f, h * 0.48f), Offset(w * 0.66f, h * 0.48f), strokeWidth = 8f, cap = StrokeCap.Round)
                drawLine(bodyColor, Offset(w * 0.66f, h * 0.48f), Offset(w * 0.68f, h * 0.80f), strokeWidth = 7f, cap = StrokeCap.Round)
                drawCircle(pivotColor, radius = 7f, center = Offset(w * 0.50f, h * 0.48f))
                drawLine(forceColor, Offset(w * 0.50f, h * 0.74f), Offset(w * 0.50f, h * 0.24f), strokeWidth = 6f, cap = StrokeCap.Round)
            }
            else -> {
                // Press / Core / Cardio schematic
                drawLine(benchColor, Offset(w * 0.32f, h * 0.24f), Offset(w * 0.36f, h * 0.78f), strokeWidth = 10f, cap = StrokeCap.Round)
                drawCircle(bodyColor, radius = 9f, center = Offset(w * 0.39f, h * 0.28f))
                drawLine(bodyColor, Offset(w * 0.39f, h * 0.38f), Offset(w * 0.42f, h * 0.74f), strokeWidth = 7f, cap = StrokeCap.Round)
                drawLine(bodyColor, Offset(w * 0.40f, h * 0.46f), Offset(w * 0.66f, h * 0.42f), strokeWidth = 6f, cap = StrokeCap.Round)
                drawCircle(pivotColor, radius = 6f, center = Offset(w * 0.40f, h * 0.46f))
                drawLine(forceColor, Offset(w * 0.48f, h * 0.45f), Offset(w * 0.80f, h * 0.38f), strokeWidth = 6f, cap = StrokeCap.Round)
            }
        }
    }
}

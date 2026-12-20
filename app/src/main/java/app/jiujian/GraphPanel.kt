package app.jiujian

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlin.math.*

@Composable
internal fun GraphPanel(graph: Relations, view: GraphView, source: String, target: String,
                        path: List<String>, choose: (String) -> Unit) {
    val nodes = view.nodes
    val bends = remember(view) { view.crossingLinks() }
    val curve = remember { Path() }
    val positions = remember(nodes) { nodes.associateBy { it.id } }
    val route = remember(path) { path.zipWithNext().flatMap { (a,b) -> listOf(a to b,b to a) }.toSet() }
    val highlighted = remember(path) { path.toSet() }
    var zoom by remember(view) { mutableFloatStateOf(1f) }
    var pan by remember(view) { mutableStateOf(Offset.Zero) }
    val onNode by rememberUpdatedState(choose)
    val shades = listOf(Pine,Color(0xff5483bc),Color(0xff9770ae),Color(0xffbf8843))
    val ink = Ink
    val base = White
    val selected = Rust
    val muted = Muted
    val pine = Pine
    val label = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
    } }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val padding = with(density) { Offset(36.dp.toPx(),42.dp.toPx()) }
    fun at(node: GraphNode,w: Float,h: Float): Offset {
        val x = (node.x-.5f)*(w-padding.x*2)*zoom + w*.5f
        val y = (node.y-.5f)*(h-padding.y*2)*zoom + h*.5f - padding.y*.24f
        return Offset(x,y) + pan
    }
    Box(Modifier.fillMaxWidth().height(if (nodes.size > 12) 360.dp else 304.dp).clip(CardShape).background(base)) {
        Canvas(Modifier.matchParentSize().semantics { contentDescription = "关系图谱，共 ${nodes.size} 人" }
            .pointerInput(view,zoom,pan,padding) {
                detectTapGestures { tap ->
                    fun distance(n: GraphNode): Float {
                        val delta = tap-at(n,size.width.toFloat(),size.height.toFloat())
                        if (sqrt(size.width.toFloat()*size.height/maxOf(1,nodes.size))*zoom < 57.dp.toPx())
                            return delta.getDistance()
                        return min(delta.getDistance(),(delta-Offset(0f,20.dp.toPx())).getDistance())
                    }
                    nodes.minByOrNull(::distance)?.takeIf { distance(it) <= 23.dp.toPx() }?.let { onNode(it.id) }
                }
            }.pointerInput(view,padding) {
                detectTransformGestures { centroid,move,factor,_ ->
                    val next = (zoom*factor).coerceIn(1f,100f)
                    val delta = centroid-Offset(size.width/2f,size.height/2f-padding.y*.24f)
                    val shift = (pan-delta)*(next/zoom)+delta+move
                    val x = size.width*(next-1f)*.5f
                    val y = size.height*(next-1f)*.5f
                    pan = Offset(shift.x.coerceIn(-x,x),shift.y.coerceIn(-y,y))
                    zoom = next
                }
            }) {
            fun pos(n: GraphNode) = at(n,size.width,size.height)
            val spacing = sqrt(size.width*size.height/maxOf(1,nodes.size))*zoom
            val showNames = spacing >= 57.dp.toPx()
            val large = spacing >= 86.dp.toPx()
            val canvas = drawContext.canvas.nativeCanvas
            fun caption(text: String, point: Offset, baseline: Float, color: Color, fontSize: Float) {
                label.textSize = fontSize
                val width = minOf(spacing*.9f,96.dp.toPx())
                val count = label.breakText(text,true,width,null)
                val display = if (count < text.length) text.take((count-1).coerceAtLeast(1)) + "…" else text
                val limit = (label.measureText(display)*.5f + 4.dp.toPx()).coerceAtMost(size.width*.5f)
                val x = point.x.coerceIn(limit,size.width-limit)
                label.style = android.graphics.Paint.Style.STROKE
                label.strokeWidth = 4.dp.toPx()
                label.color = base.toArgb()
                canvas.drawText(display,x,baseline,label)
                label.style = android.graphics.Paint.Style.FILL
                label.color = color.toArgb()
                canvas.drawText(display,x,baseline,label)
            }
            for (edge in view.edges) {
                val a = pos(positions.getValue(edge.from))
                val b = pos(positions.getValue(edge.to))
                val active = route.isNotEmpty() && (edge.from to edge.to) in route
                val mutual = view.focus != null && edge.from != view.focus && edge.to != view.focus
                val color = when {
                    active -> selected
                    mutual -> selected.copy(alpha = .46f)
                    view.focus != null -> pine.copy(alpha = .40f)
                    else -> ink.copy(alpha = .21f)
                }
                val stroke = if (active) 3.dp.toPx() else 1.5.dp.toPx()
                if (bends.isNotEmpty() && edge.key in bends) {
                    val d = b-a
                    val normal = Offset(d.y,-d.x)
                    val side = if (abs(d.x) >= abs(d.y)) sign(d.x) else sign(d.y)
                    val bend = minOf(.58f,130.dp.toPx()*zoom/d.getDistance())
                    val control = (a+b)*.5f + normal*(side*bend)
                    curve.reset()
                    curve.moveTo(a.x,a.y)
                    curve.quadraticTo(control.x,control.y,b.x,b.y)
                    drawPath(curve,color,style = Stroke(stroke))
                } else drawLine(color,a,b,stroke)
            }
            for (node in nodes) {
                val point = pos(node)
                if (point.x !in 0f..size.width || point.y !in 0f..size.height) continue
                val active = node.id == source || node.id == target || node.id in highlighted
                val independent = graph.degree(node.id) == 0
                val color = when {
                    active -> selected
                    independent -> muted
                    else -> shades[node.group%shades.size]
                }
                val radius = when {
                    node.id == view.focus -> 18.dp.toPx()
                    large -> 13.dp.toPx()
                    showNames -> 8.dp.toPx()
                    else -> (spacing*.16f).coerceIn(1.dp.toPx(),5.dp.toPx())
                }
                drawCircle(base,radius*1.35f,point)
                drawCircle(color.copy(alpha = .14f),radius*1.35f,point)
                drawCircle(color,radius,point)
                val person = graph.people.getValue(node.id)
                if (large && person.name.isNotEmpty()) {
                    label.textSize = 13.sp.toPx().coerceAtMost(radius*1.25f)
                    label.color = base.toArgb()
                    canvas.drawText(person.name.substring(0,person.name.offsetByCodePoints(0,1)),
                        point.x,point.y-(label.ascent()+label.descent())/2,label)
                }
                if (showNames || active) {
                    val y = point.y+radius+16.dp.toPx()
                    caption(person.name,point,y,if (active) selected else ink,13.sp.toPx())
                    if (large && (nodes.size <= 7 || zoom > 1.5f) && view.focus != null && node.id != view.focus)
                        caption(graph.label(view.focus,node.id),point,y+16.dp.toPx(),pine,11.sp.toPx())
                }
            }
        }
        IconButton({ zoom = 1f; pan = Offset.Zero },Modifier.align(Alignment.TopEnd)) {
            Icon(Icons.Outlined.CenterFocusStrong,"重置图谱",tint = muted)
        }
    }
}

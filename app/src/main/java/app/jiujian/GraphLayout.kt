package app.jiujian

import kotlin.math.*

internal data class GraphNode(val id: String, val x: Float, val y: Float, val group: Int)
internal data class GraphView(val nodes: List<GraphNode>, val edges: List<Bond>, val focus: String?)

// Only bend a link if a third person sits in its way. Work in layout space so
// zooming and panning never change the routing, and check each cluster separately.
internal fun GraphView.crossingLinks(): Set<String> {
    val index = nodes.associateBy { it.id }
    val clusters = nodes.groupBy { it.group }
    return buildSet {
        for (edge in edges) {
            val a = index.getValue(edge.from)
            val b = index.getValue(edge.to)
            val dx = b.x-a.x
            val dy = b.y-a.y
            val length2 = dx*dx+dy*dy
            val cluster = clusters.getValue(a.group)
            // Bound work for very large graphs, checking only the hub there.
            val candidates = if (cluster.size <= 120) cluster else cluster.take(1)
            if (candidates.any { c ->
                val along = (c.x-a.x)*dx+(c.y-a.y)*dy
                val cross = (c.x-a.x)*dy-(c.y-a.y)*dx
                along > 0f && along < length2 && c.id != a.id && c.id != b.id &&
                    cross*cross < minOf(.003f,length2*.006f)*length2
            }) add(edge.key)
        }
    }
}

private data class Cluster(val ids: List<String>, val group: Int)

// A singleton has no implied connection to any other singleton. Share a grid for
// these contacts, without adding them to the real circles or shortest paths.
internal fun Relations.view(focusId: String = "", circleId: String = "", isolatesOnly: Boolean = false): GraphView {
    val focus = focusId.takeIf { it in people }
    val selected = circles.indexOfFirst { it.first() == circleId }
    val groups = when {
        focus != null -> listOf(Cluster(listOf(focus) + neighbors(focus),0))
        isolatesOnly -> listOf(Cluster(independent,-1))
        selected >= 0 -> listOf(Cluster(circles[selected],selected))
        else -> buildList {
            circles.forEachIndexed { index, ids -> add(Cluster(ids,index)) }
            if (independent.isNotEmpty()) add(Cluster(independent,-1))
        }
    }.filter { it.ids.isNotEmpty() }.sortedByDescending { it.ids.size }
    val nodes = ArrayList<GraphNode>()
    fun place(group: Cluster, left: Float, top: Float, w: Float, h: Float) {
        val n = group.ids.size
        fun put(i: Int,x: Float,y: Float) {
            nodes += GraphNode(group.ids[i],left + x*w,top + y*h,group.group)
        }
        if (group.group < 0) {
            val cols = sqrt(n*w*1.12f/h).roundToInt().coerceIn(1,n)
            val rows = (n+cols-1)/cols
            for (i in 0 until n) {
                val rowSize = min(cols,n-i/cols*cols)
                put(i, .5f + (i%cols-(rowSize-1)/2f)/cols, (i/cols+.5f)/rows)
            }
            return
        }
        if (n == 2 && focus == null) {
            if (w >= h*.8f) { put(0,.22f,.5f); put(1,.78f,.5f) }
            else { put(0,.5f,.22f); put(1,.5f,.78f) }
            return
        }
        // Keep the selected person fixed at the center. Rings scale with degree
        // so a large neighborhood needs no sampling, even in a profile.
        val centered = focus != null || n >= 5
        var i = 0
        if (centered) put(i++,.5f,.5f)
        if (i == n) return
        val rings = if (n-i <= 9) 1 else ceil((sqrt(1.0+4.0*(n-i)/3)-1)/2).toInt()
        for (ring in 1..rings) {
            val count = if (rings == 1) n-i else minOf(n-i,6*ring)
            val radius = (if (groups.size == 1) .46f else .36f)*ring/rings
            val start = when {
                count <= 2 -> 0.0
                count == 4 && !centered -> PI/4
                else -> -PI/2
            }
            for (j in 0 until count) {
                val angle = 2*PI*j/count + start + if (ring % 2 == 0) PI/6 else 0.0
                put(i++,.5f+radius*cos(angle).toFloat(),.5f+radius*sin(angle).toFloat())
            }
        }
    }
    // Allocate space by population. Equal-sized component tiles squeeze a large
    // circle down to the size of one person when many people are unconnected.
    fun split(from: Int,to: Int,left: Float,top: Float,w: Float,h: Float) {
        if (to == from+1) return place(groups[from],left,top,w,h)
        val count = (from until to).sumOf { groups[it].ids.size }
        var cut = from+1
        var allocated = groups[from].ids.size
        while (cut < to-1 && allocated*2 + groups[cut].ids.size <= count)
            allocated += groups[cut++].ids.size
        val fraction = (allocated.toFloat()/count).coerceIn(.18f,.82f)
        if (w*1.18f >= h) {
            split(from,cut,left,top,w*fraction,h)
            split(cut,to,left+w*fraction,top,w*(1-fraction),h)
        } else {
            split(from,cut,left,top,w,h*fraction)
            split(cut,to,left,top+h*fraction,w,h*(1-fraction))
        }
    }
    if (groups.isNotEmpty()) split(0,groups.size,0f,0f,1f,1f)
    val visible = nodes.mapTo(hashSetOf()) { it.id }
    return GraphView(nodes,edges.filter { it.from in visible && it.to in visible },focus)
}

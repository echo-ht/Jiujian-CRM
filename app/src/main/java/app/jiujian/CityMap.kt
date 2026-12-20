package app.jiujian

import android.content.res.AssetManager
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import java.time.LocalDate
import kotlinx.coroutines.*

internal fun cityKey(raw: String) = raw.trim().let { it.removeSuffix("市").trim().ifBlank { it } }.lowercase()

internal class Atlas(assets: AssetManager) {
    val land = Path()
    private val places = mutableMapOf<String,Offset>()
    init {
        assets.open("land.txt").bufferedReader().useLines { lines ->
            for (line in lines) {
                val nums = line.split(' ')
                land.moveTo(nums[0].toFloat(),-nums[1].toFloat())
                for (i in 2 until nums.size step 2) land.lineTo(nums[i].toFloat(),-nums[i+1].toFloat())
                land.close()
            }
        }
        assets.open("places.txt").bufferedReader().useLines { lines ->
            for (line in lines) {
                val fields = line.split('\t')
                val point = Offset(fields[0].toFloat(),-fields[1].toFloat())
                for (name in fields.drop(2)) places.putIfAbsent(cityKey(name),point)
            }
        }
        // Also accept common simplified spellings when the source uses traditional names.
        val variants = mapOf("北京" to "beijing","上海" to "shanghai","杭州" to "hangzhou",
            "广州" to "guangzhou","深圳" to "shenzhen","台北" to "taipei",
            "重庆" to "chongqing","澳门" to "macau","香港" to "hong kong","宁波" to "ningbo",
            "厦门" to "xiamen","济南" to "jinan","青岛" to "qingdao","苏州" to "suzhou",
            "纽约" to "new york","旧金山" to "san francisco","伦敦" to "london","东京" to "tokyo")
        for ((cn,en) in variants) places[en]?.let { places.putIfAbsent(cn,it) }
    }
    fun find(city: String): Offset? {
        val key = cityKey(city)
        return places[key] ?: places[key.substringAfterLast("省")]
    }
}

private const val CITY_BATCH = 36

internal data class City(val key: String, val label: String, val people: List<Profile>, val point: Offset?)

internal fun cityGroups(profiles: List<Profile>, atlas: Atlas? = null): List<City> =
    profiles.filter { it.person.active }.groupBy { cityKey(it.person.city) }.map { (key,people) ->
        val name = people.minBy { it.person.city.trim().length }.person.city.trim()
        City(key,name.ifBlank { "未填城市" },people,if (key.isEmpty()) null else atlas?.find(name))
    }.sortedWith(compareBy<City> { it.key.isEmpty() }.thenByDescending { it.people.size }.thenBy { it.label })

@Composable
fun CityMap(profiles: List<Profile>,today: LocalDate,show: (Person) -> Unit) {
    val assets = LocalContext.current.assets
    var failed by remember { mutableStateOf(false) }
    val atlas by produceState<Atlas?>(null) {
        value = withContext(Dispatchers.Default) { runCatching { Atlas(assets) }.getOrNull() }
        failed = value == null
    }
    val cities = remember(profiles,atlas) { cityGroups(profiles,atlas) }
    var active by rememberSaveable { mutableStateOf<String?>(null) }
    var foundId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = cities.find { it.key == active }
    val plotted = remember(cities) { cities.filter { it.point != null } }
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    var picking by remember { mutableStateOf(false) }
    fun choose(key: String?, personId: String? = null) {
        active = key
        foundId = personId
        scope.launch { scroll.scrollToItem(0) }
    }
    if (picking) PersonPicker(profiles.map { it.person },{ picking = false }) {
        picking = false
        choose(cityKey(it.city),it.id)
    }
    LazyColumn(state = scroll,contentPadding = listPadding,verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            val map = atlas
            if (map != null) {
                if (plotted.isNotEmpty()) MapPanel(map,plotted,selected) { choose(if (active == it) null else it) }
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                    Text("已标出 ${plotted.size} 个城市 · ${plotted.sumOf { it.people.size }} 人",Modifier.weight(1f),fontWeight = Bold)
                    if (cities.isNotEmpty()) TextButton({ picking = true }) {
                        Icon(Icons.Outlined.Search,null,Modifier.size(18.dp))
                        Text("找人")
                    }
                }
                if (cities.isNotEmpty()) Text(
                    if (selected == null) "按常住城市离线估算。点城市看同城人脉，点下方姓名看档案。"
                    else "按常住城市离线估算，同名城市优先匹配人口较多的地点。",
                    color = Muted,fontSize = 13.sp)
            } else if (failed) Text("地图暂时不可用，仍可按城市浏览。")
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (selected != null) {
            item {
                Section("${selected.label} · ${selected.people.size} 人","全部城市") { choose(null) }
                if (selected.point == null && atlas != null)
                    Text(if (selected.key.isEmpty()) "可在档案里补充常住城市。" else "离线地图未匹配到这个地名。",color = Muted)
            }
            val sorted = if (foundId == null) selected.people else selected.people.sortedByDescending { it.person.id == foundId }
            items(sorted,key = { it.person.id }) { PersonRow(it,today,show) }
        } else {
            if (cities.isEmpty()) item { Text("在联系人资料中填写常住城市后，就能在这里查看分布。") }
            // Bound composition work for large cities while keeping every name available.
            for (city in cities) {
                items((city.people.size+CITY_BATCH-1)/CITY_BATCH, key = { "city:$it:${city.key}" }) { page ->
                    CityNames(city,page,atlas != null,{ choose(city.key) },show)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CityNames(city: City, page: Int, ready: Boolean, choose: () -> Unit, show: (Person) -> Unit) {
    val names = city.people.subList(page*CITY_BATCH,minOf((page+1)*CITY_BATCH,city.people.size))
    Row(Modifier.fillMaxWidth().clip(CardShape).background(White).padding(horizontal = 12.dp,vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.fillMaxWidth(.26f).clip(RoundedCornerShape(10.dp)).clickable(onClick = choose).padding(4.dp)) {
            Text(city.label,fontSize = 16.sp,fontWeight = Bold,color = if (city.point == null) Muted else Pine)
            val state = if (city.point == null && ready && city.key.isNotEmpty()) " · 未标出" else ""
            Text(if (page == 0) "${city.people.size} 人$state" else "续 · 第 ${page+1} 组",fontSize = 12.sp,color = Muted)
        }
        FlowRow(Modifier.weight(1f),horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (profile in names) {
                val p = profile.person
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Mint)
                    .clickable(onClickLabel = "查看${p.name}的档案") { show(p) }
                    .heightIn(min = 42.dp).padding(horizontal = 11.dp,vertical = 5.dp),contentAlignment = Alignment.Center) {
                    Text(p.name,color = Pine,fontSize = 15.sp)
                }
            }
        }
    }
}

private data class Pin(val city: City,val at: Offset)
private data class MapLabel(val pin: Pin,val box: Rect,val title: String,val names: String)

// A callout either shows the whole group or an explicit count. Never pick an
// arbitrary representative. Keep both markers and the map controls tappable.
private fun labelPins(pins: List<Pin>,width: Float,height: Float,dp: Float,paint: android.graphics.Paint): List<MapLabel> {
    val gap = 13*dp
    val margin = 6*dp
    val reserved = mutableListOf(Rect(width-48*dp,0f,width,48*dp),Rect(width-96*dp,height-48*dp,width,height))
    val labels = mutableListOf<MapLabel>()
    // Dense clusters are checked against nearby markers, not every city in the atlas.
    val cell = 48*dp
    val buckets = pins.groupBy { (it.at.x/cell).toInt() to (it.at.y/cell).toInt() }
    fun obstructed(rect: Rect): Boolean {
        for (x in (rect.left/cell).toInt()..(rect.right/cell).toInt()) {
            for (y in (rect.top/cell).toInt()..(rect.bottom/cell).toInt()) {
                if (buckets[x to y]?.any { rect.contains(it.at) } == true) return true
            }
        }
        return false
    }
    val line = paint.textSize*1.35f
    for (pin in pins) {
        val people = pin.city.people
        val title = pin.city.label + " · ${people.size} 人"
        val names = if (people.size <= 6) people.joinToString("、") { it.person.name } else ""
        val (x,y) = pin.at
        for (detail in listOf(names,"").distinct()) {
            val w = maxOf(paint.measureText(title),paint.measureText(detail))+16*dp
            val h = line*(if (detail.isEmpty()) 1 else 2)+8*dp
            if (w > width*.58f || w > width-2*margin || h > height-2*margin) continue
            val candidates = listOf(Offset(x+gap,y-h/2),Offset(x-gap-w,y-h/2),
                Offset(x-w/2,y-gap-h),Offset(x-w/2,y+gap),
                Offset(x+gap,y-gap-h),Offset(x-gap-w,y-gap-h),Offset(x+gap,y+gap),Offset(x-gap-w,y+gap))
            val box = candidates.map {
                val left = it.x.coerceIn(margin,width-w-margin)
                val top = it.y.coerceIn(margin,height-h-margin)
                Rect(left,top,left+w,top+h)
            }.firstOrNull { rect ->
                reserved.none { it.overlaps(rect) } && !obstructed(rect.inflate(10*dp))
            } ?: continue
            labels.add(MapLabel(pin,box,title,detail))
            reserved.add(box.inflate(4*dp))
            break
        }
    }
    return labels
}

@Composable
private fun MapPanel(atlas: Atlas,cities: List<City>,selected: City?,choose: (String) -> Unit) {
    val points = remember(cities) { cities.mapNotNull { it.point } }
    val left = points.minOf { it.x }
    val right = points.maxOf { it.x }
    val top = points.minOf { it.y }
    val bottom = points.maxOf { it.y }
    val initial = Offset((left+right)/2,(top+bottom)/2)
    val span = maxOf(5f,(right-left)*1.25f,(bottom-top)*1.95f).coerceAtMost(400f)
    var focus by remember(initial,selected) { mutableStateOf(selected?.point ?: initial) }
    var width by remember(span,selected) { mutableFloatStateOf(if (selected?.point == null) span else minOf(8f,span)) }
    val sea = Mint
    val coast = Pine
    val dot = Rust
    val outline = White
    val ink = Ink
    val density = LocalDensity.current
    val label = remember(density) { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
        textSize = with(density) { 12.sp.toPx() }
        isFakeBoldText = true
    } }
    val onCity by rememberUpdatedState(choose)
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.42f).clip(CardShape).background(sea)) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val mid = Offset(w/2,h/2)
        val pins = remember(cities,w,h,width,focus) {
            cities.mapNotNull { city ->
                val at = mid + (requireNotNull(city.point)-focus)*(w/width)
                if (at.x in 0f..w && at.y in 0f..h) Pin(city,at) else null
            }
        }
        val labels = remember(pins,selected,label,w,h) {
            val ordered = if (selected == null) pins else pins.sortedByDescending { it.city.key == selected.key }
            labelPins(ordered,w,h,density.density,label)
        }
        Canvas(Modifier.matchParentSize().semantics { contentDescription = "常住城市分布，${cities.size} 个城市" }
            .pointerInput(pins,labels) {
                detectTapGestures { tap ->
                    val hit = labels.firstOrNull { it.box.contains(tap) }?.pin ?:
                        pins.minByOrNull { (it.at-tap).getDistance() }?.takeIf { (it.at-tap).getDistance() <= 22.dp.toPx() }
                    hit?.let { onCity(it.city.key) }
                }
            }.pointerInput(initial,span,selected,w,h) {
                detectTransformGestures { centroid,pan,zoom,_ ->
                    val nextWidth = (width/zoom).coerceIn(.25f,400f)
                    val next = focus + (centroid-mid)*((width-nextWidth)/w) - pan*(nextWidth/w)
                    focus = Offset(next.x.coerceIn(-180f,180f),next.y.coerceIn(-90f,90f))
                    width = nextWidth
                }
            }) {
            val ratio = size.width/width
            for (i in -18..18) {
                val pos = center + (Offset(i*10f,i*10f)-focus)*ratio
                drawLine(coast.copy(alpha = .08f),Offset(pos.x,0f),Offset(pos.x,size.height))
                drawLine(coast.copy(alpha = .08f),Offset(0f,pos.y),Offset(size.width,pos.y))
            }
            translate(center.x-focus.x*ratio,center.y-focus.y*ratio) {
                scale(ratio,ratio,Offset.Zero) { drawPath(atlas.land,coast.copy(alpha = .19f)) }
            }
            for (tag in labels) {
                val b = tag.box
                val color = if (tag.pin.city.key == selected?.key) dot else coast
                drawLine(color.copy(alpha = .65f),tag.pin.at,b.center,1.4.dp.toPx())
                drawRoundRect(outline,b.topLeft,b.size,androidx.compose.ui.geometry.CornerRadius(9.dp.toPx()))
                val canvas = drawContext.canvas.nativeCanvas
                val line = label.textSize*1.35f
                val baseline = b.center.y-(label.ascent()+label.descent())/2 - if (tag.names.isEmpty()) 0f else line/2
                label.color = color.toArgb()
                canvas.drawText(tag.title,b.center.x,baseline,label)
                if (tag.names.isNotEmpty()) {
                    label.color = ink.toArgb()
                    canvas.drawText(tag.names,b.center.x,baseline+line,label)
                }
            }
            for (pin in pins.sortedBy { it.city.key == selected?.key }) {
                val radius = (5 + minOf(pin.city.people.size,3)).dp.toPx()
                val color = if (pin.city.key == selected?.key) dot else coast
                drawCircle(color.copy(alpha = .18f),radius*1.8f,pin.at)
                drawCircle(outline,radius+2.dp.toPx(),pin.at)
                drawCircle(color,radius,pin.at)
            }
        }
        IconButton({ focus = initial; width = span },Modifier.align(Alignment.TopEnd)) {
            Icon(Icons.Outlined.CenterFocusStrong,"重置地图",tint = Pine)
        }
        Row(Modifier.align(Alignment.BottomEnd)) {
            IconButton({ width = (width*1.5f).coerceAtMost(400f) }) { Icon(Icons.Outlined.Remove,"缩小") }
            IconButton({ width = (width/1.5f).coerceAtLeast(.25f) }) { Icon(Icons.Outlined.Add,"放大") }
        }
    }
}

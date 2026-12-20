package app.jiujian

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp

@Composable
fun Flight(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Brush.linearGradient(listOf(Color(0xff124e47), Color(0xff207566))))
        val unit = minOf(w / 340f, h / 164f)
        translate(w - unit * 340, h - unit * 164) {
            scale(unit, unit, Offset.Zero) {
                fun land(c: Long, path: Path.() -> Unit) {
                    drawPath(Path().apply(path), Color(c))
                }
                drawCircle(Color(0x19F5D497), 56f, Offset(280f, 90f))
                drawCircle(Color(0xFFFFC186), 35f, Offset(280f, 90f))
                land(0xff45947E) {
                    moveTo(125f,164f); quadraticTo(195f,52f,269f,105f)
                    quadraticTo(310f,121f,340f,78f); lineTo(340f,164f); close()
                }
                land(0xff2A7C69) {
                    moveTo(60f,164f); cubicTo(118f,144f,168f,98f,245f,125f)
                    quadraticTo(285f,132f,340f,104f); lineTo(340f,164f); close()
                }
                land(0xff10554E) {
                    moveTo(133f,164f); cubicTo(190f,140f,222f,165f,275f,133f)
                    quadraticTo(315f,115f,340f,120f); lineTo(340f,164f); close()
                }
                val trail = Path().apply {
                    moveTo(143f,147f); cubicTo(210f,127f,215f,88f,195f,95f)
                    cubicTo(165f,110f,220f,133f,251f,68f)
                }
                drawPath(trail, Color(0xCCEFFBE9), style = Stroke(1.5f, cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f,5f))))
                land(0xffA0DCCE) {
                    moveTo(244f,62f); lineTo(249f,82f); lineTo(295f,25f); close()
                }
                land(0xffFAFAE9) {
                    moveTo(216f,55f); lineTo(296f,24f); lineTo(245f,63f); close()
                }
                land(0xffDBF5E7) {
                    moveTo(253f,66f); lineTo(296f,24f); lineTo(273f,82f); close()
                }
                listOf(Offset(198f,42f),Offset(315f,59f),Offset(223f,24f)).forEach {
                    drawCircle(Color(0xB2F5F6E5), 1.7f, it)
                }
            }
        }
    }
}

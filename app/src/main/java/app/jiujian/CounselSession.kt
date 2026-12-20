package app.jiujian

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

private data class Branch(val parent: CounselReply,val draft: String?,val turn: ForecastTurn)

internal class CounselSession {
    private var path by mutableStateOf(emptyList<Branch>())
    val turns get() = path.map { it.turn }
    fun fork(i: Int) {
        val parent = reply ?: return
        if (path.size >= MAX_FORECAST || i !in parent.actions.indices) return
        val actor = path.lastOrNull()?.turn?.actor ?: "对方"
        val selected = parent.turn(i,actor)
        // Custom choices may embed internal prices in both the title and the proposed move.
        val turn = if (path.isEmpty() && mode == Counsel.COMPARE) selected.copy(action = "") else selected
        path = path + Branch(parent,draft,turn)
        // Never seed a role with the private adviser draft.
        if (path.size == 1) draft = ""
        reply = null
    }
    fun edit(turn: ForecastTurn) {
        val old = path.lastOrNull()?.turn ?: return
        val switching = old.actor != turn.actor
        if (switching) draft = ""
        path = path.dropLast(1)+path.last().copy(turn = if (switching) turn.copy(action = "") else turn)
    }
    fun rewind() {
        val previous = path.lastOrNull() ?: return
        path = path.dropLast(1)
        draft = previous.draft
        reply = previous.parent
    }
    var mode by mutableStateOf<Counsel?>(null)
    var question by mutableStateOf("")
    var reply by mutableStateOf<CounselReply?>(null)
    var draft by mutableStateOf<String?>(null)
    var a by mutableStateOf("立即推进")
    var b by mutableStateOf("等待并准备备选")
    var role by mutableStateOf("对方")
        private set
    fun selectRole(actor: String) {
        if (actor == role) return
        role = actor
        draft = ""
        reply = null
    }
    var origin: ShiftSource? = null
        private set
    fun open(value: Counsel?,challenge: String = "",source: ShiftSource? = null) {
        origin = source
        path = emptyList()
        mode = value
        question = challenge
        draft = null
        reply = null
    }
}

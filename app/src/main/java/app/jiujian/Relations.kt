package app.jiujian

import java.util.ArrayDeque

// Both directions share the same Bond. Only active endpoints can be visited.
class Relations(book: Book) {
    val people = book.people.filterValues { it.active }
    val edges = book.bonds.values.filter { !it.deleted && it.from in people && it.to in people }
    private val adjacent = mutableMapOf<String,MutableMap<String,Bond>>()
    val circles: List<List<String>>
    val independent: List<String>
    val isolated get() = independent.size

    init {
        for (b in edges) {
            adjacent.getOrPut(b.from) { linkedMapOf() }[b.to] = b
            adjacent.getOrPut(b.to) { linkedMapOf() }[b.from] = b
        }
        independent = people.keys.filterNot { it in adjacent }
            .sortedWith(compareBy<String> { people.getValue(it).name }.thenBy { it })
        val remaining = adjacent.keys.sortedWith(compareByDescending<String> { degree(it) }
            .thenBy { people.getValue(it).name }.thenBy { it }).toMutableSet()
        val groups = mutableListOf<List<String>>()
        while (remaining.isNotEmpty()) {
            val start = remaining.first()
            val group = mutableListOf(start)
            remaining.remove(start)
            var cursor = 0
            while (cursor < group.size) {
                val id = group[cursor++]
                for (next in neighbors(id)) if (remaining.remove(next)) group.add(next)
            }
            groups.add(group)
        }
        circles = groups.sortedByDescending { it.size }
    }

    fun degree(id: String) = adjacent[id]?.size ?: 0
    fun label(a: String,b: String) = adjacent[a]?.get(b)?.label(a).orEmpty()
    fun neighbors(id: String) = adjacent[id].orEmpty().keys.sortedWith(compareBy<String> { people.getValue(it).name }.thenBy { it })
    fun common(a: String,b: String) = if (a == b) emptyList() else neighbors(a).filter { it in adjacent[b].orEmpty() }

    fun shortest(a: String,b: String): List<String> {
        if (a !in people || b !in people) return emptyList()
        val parent = mutableMapOf(a to a)
        val todo = ArrayDeque<String>()
        todo.add(a)
        while (todo.isNotEmpty()) {
            val id = todo.removeFirst()
            if (id == b) {
                val result = mutableListOf(b)
                while (result.last() != a) result.add(parent.getValue(result.last()))
                return result.asReversed()
            }
            for (n in neighbors(id)) if (parent.putIfAbsent(n,id) == null) todo.add(n)
        }
        return emptyList()
    }
}

// Only edges joining two of the current person's visible neighbors matter.
// Avoid rescanning and sorting the entire graph for each neighbor.
internal fun Book.mutualContacts(neighbors: Set<String>): Map<String,List<String>> {
    val result = mutableMapOf<String,MutableList<String>>()
    for (b in bonds.values) {
        if (b.deleted || b.from !in neighbors || b.to !in neighbors) continue
        result.getOrPut(b.from) { mutableListOf() }.add(b.to)
        result.getOrPut(b.to) { mutableListOf() }.add(b.from)
    }
    return result.mapValues { (_,ids) -> ids.sortedWith(compareBy<String> { people[it]?.name }.thenBy { it }) }
}

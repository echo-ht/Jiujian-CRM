package app.jiujian

import org.junit.Assert.*
import org.junit.Test

class GraphLayoutTest {
    private fun sample(n: Int) = Book().addAll((0 until n).map { Person(id = "p$it",name = "同名") })

    @Test fun overviewIncludesEveryIndependentPersonWithAndWithoutEdges() {
        val people = sample(10)
        val plain = Relations(people).view()
        assertEquals(people.people.keys,plain.nodes.map { it.id }.toSet())
        assertTrue(plain.nodes.all { it.group < 0 })
        assertTrue(plain.edges.isEmpty())
        val graph = Relations(people.connect(Bond("p0","p1","朋友")).connect(Bond("p2","p3","同事")))
        assertEquals(2,graph.circles.size)
        assertEquals(6,graph.isolated)
        assertEquals(10,graph.view().nodes.size)
        assertEquals(6,graph.view(isolatesOnly = true).nodes.size)
        assertEquals(2,graph.view(circleId = graph.circles.first().first()).nodes.size)
        assertEquals("p7",graph.view("p7").nodes.single().id)
        assertTrue(graph.shortest("p7","p1").isEmpty())
    }

    @Test fun focusIncludesEveryNeighborAndOnlyTheirRealEdges() {
        var book = sample(14)
        for (i in 1..10) book = book.connect(Bond("p0","p$i","介绍人","被介绍人"))
        book = book.connect(Bond("p1","p2","朋友")).connect(Bond("p2","p11","同学"))
        book = book.save(book.people.getValue("p3").copy(trashed = true))
        val graph = Relations(book)
        val focus = graph.view("p0")
        assertEquals(10,focus.nodes.size)
        assertEquals(10,focus.edges.size)
        assertTrue(focus.nodes.none { it.id in setOf("p3","p11") })
        assertEquals(GraphNode("p0",.5f,.5f,0),focus.nodes.first())
        assertEquals("被介绍人",graph.label("p2","p0"))
        assertEquals(setOf("p0","p1","p2","p11"),graph.view("p2").nodes.map { it.id }.toSet())
        assertEquals(13,graph.view("p3").nodes.size)
        assertTrue(graph.view().nodes.none { it.id == "p3" })
    }

    @Test fun mutualConnectionGoesAroundTheCenterPerson() {
        val mutual = Bond("p1","p2","同学")
        val graph = Relations(sample(3).connect(Bond("p0","p1","朋友"))
            .connect(Bond("p0","p2","同事")).connect(mutual))
        assertEquals(setOf(mutual.key),graph.view("p0").crossingLinks())
        assertTrue(graph.view().crossingLinks().isEmpty())
    }

    @Test fun largeDisconnectedLayoutsAreDeterministicAndNeverReuseAPoint() {
        val rows = sample(5000)
        val links = (1..2000).map { Bond("p0","p$it","同事") } +
            (2001..2999 step 2).map { Bond("p$it","p${it+1}","朋友") }
        val graph = Relations(rows.copy(bonds = links.associateBy { it.key }))
        val view = graph.view()
        assertEquals(5000,view.nodes.size)
        assertEquals(5000,view.nodes.distinctBy { it.x to it.y }.size)
        assertTrue(view.nodes.all { it.x in 0f..1f && it.y in 0f..1f })
        assertEquals(view,graph.view())
    }

    @Test fun cityRosterKeepsUnknownPlacesAndEveryNamesake() {
        val rows = listOf(" 深圳 ","深圳市","小镇","", "Paris","PARIS").mapIndexed { i,name ->
            Person(id = "p$i",city = name,name = "顾言")
        } + Person(name = "旧档",city = "上海",trashed = true)
        val cities = cityGroups(rows.map { Profile(it,null) })
        assertEquals(4,cities.size)
        assertEquals(2,cities.single { it.key == "深圳" }.people.size)
        assertEquals(2,cities.single { it.key == "paris" }.people.size)
        assertEquals("未填城市",cities.last().label)
        assertEquals(6,cities.flatMap { it.people }.map { it.person.id }.distinct().size)
    }
}

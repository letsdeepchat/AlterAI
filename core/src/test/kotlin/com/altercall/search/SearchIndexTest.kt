package com.altercall.search

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SearchIndexTest {

    private data class P(val name: String, val number: String?)
    private fun index(vararg p: P) = SearchIndex(p.toList(), P::name, P::number)
    private fun SearchIndex<P>.names(q: String) = ranked(SearchQuery.of(q)).map { it.name }

    private val people = index(
        P("Aarav Vivekanand", "+91 98765 00001"), P("Dr. Vivek Rao", "098765 00002"), P("José Pinto", "+351 912 345 678"),
        P("Vivek", "+91-90000-11111"), P("Vivek Bhai B", "98765 43210"), P("Plumber 2", "1600123456"), P("Hidden", null),
    )

    @Test fun `the closest name comes first, then names that start with it, then words, then the middle of a word`() {
        assertThat(people.names("vivek")).containsExactly("Vivek", "Vivek Bhai B", "Aarav Vivekanand", "Dr. Vivek Rao").inOrder()
        assertThat(people.names("ivek")).containsExactly("Aarav Vivekanand", "Dr. Vivek Rao", "Vivek", "Vivek Bhai B").inOrder()
    }

    @Test fun `words match in any order and case and accents don't matter`() {
        assertThat(people.names("rao vivek")).containsExactly("Dr. Vivek Rao")
        assertThat(people.names("  VIVEK   b")).containsExactly("Vivek Bhai B")
        assertThat(people.names("jose")).containsExactly("José Pinto")
        assertThat(people.names("JOSÉ")).containsExactly("José Pinto")
    }

    @Test fun `numbers match whatever way they are written`() {
        for (q in listOf("98765 4", "+91 98765 4", "098765-4", "+919876543210", "(98765) 43210")) assertThat(people.names(q)).containsExactly("Vivek Bhai B")
        assertThat(people.names("11111")).containsExactly("Vivek")
        // A number that starts with the digits comes before one that only contains them.
        assertThat(people.names("1600").first()).isEqualTo("Plumber 2")
    }

    @Test fun `digits in a name are found too, and a row without a number never matches digits`() {
        assertThat(people.names("2")).contains("Plumber 2")
        assertThat(people.names("0")).doesNotContain("Hidden")
        assertThat(people.names("plumber 2")).containsExactly("Plumber 2")
    }

    @Test fun `no match is empty and a blank query is everything`() {
        assertThat(people.names("zzz")).isEmpty()
        assertThat(people.names("   ")).hasSize(people.size)
    }

    @Test fun `history keeps its order`() {
        val calls = index(P("Dr. Vivek Rao", "1"), P("Asha", "2"), P("Vivek", "3"), P("Dr. Vivek Rao", "1"))
        assertThat(calls.matches(SearchQuery.of("vivek")).map { it.name }).containsExactly("Dr. Vivek Rao", "Vivek", "Dr. Vivek Rao").inOrder()
    }

    @Test fun `a keystroke over ten thousand rows takes a few milliseconds`() {
        val big = SearchIndex((0 until 10_000).map { P("Person Number$it Kumar", "+91 9${(100_000_000 + it)}") }, P::name, P::number)
        val typed = "number9999 kumar"
        repeat(3) { for (n in 1..typed.length) big.ranked(SearchQuery.of(typed.take(n))) } // warm up
        val worst = (1..typed.length).maxOf { n -> val t = System.nanoTime(); big.ranked(SearchQuery.of(typed.take(n))); (System.nanoTime() - t) / 1_000_000.0 }
        println("worst keystroke over ${big.size} rows: %.1f ms".format(worst))
        assertThat(worst).isLessThan(150.0) // generous: CI machines stall; typical is under 10 ms
    }
}

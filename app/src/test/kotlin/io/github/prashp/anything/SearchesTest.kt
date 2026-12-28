package io.github.prashp.anything

import io.github.prashp.anything.engine.SearchMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SearchesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun texts(searches: List<KeptSearch>) = searches.map { it.text }

    @Test
    fun whatIsTypedOnTheWayToASearchIsNotASearchOfItsOwn() {
        val searches = Searches()
        // Each stood for a moment with results on the screen.
        for (text in listOf("rep", "repo", "report")) searches.remember(KeptSearch(text), firm = false)
        assertEquals(listOf("report"), texts(searches.recent))

        // Something else is another search.
        searches.remember(KeptSearch("budget"), firm = false)
        assertEquals(listOf("budget", "report"), texts(searches.recent))
    }

    @Test
    fun aSearchWhoseResultWasUsedStaysWhenTypingGoesOn() {
        val searches = Searches()
        searches.remember(KeptSearch("rep"), firm = true)
        searches.remember(KeptSearch("report"), firm = false)
        assertEquals(listOf("report", "rep"), texts(searches.recent))
    }

    @Test
    fun theSameWordsMeantAnotherWayAreAnotherSearch() {
        val searches = Searches()
        searches.remember(KeptSearch("rep"), firm = false)
        searches.remember(KeptSearch("report", mode = SearchMode.NAMES), firm = false)
        assertEquals(listOf("report", "rep"), texts(searches.recent))
    }

    @Test
    fun aSearchIsListedOnceWithTheNewestFirstAndEmptyOnesNotAtAll() {
        val searches = Searches()
        for (text in listOf("one", "two", "  one  ", "", "   ")) searches.remember(KeptSearch(text), firm = true)
        assertEquals(listOf("one", "two"), texts(searches.recent))

        repeat(80) { searches.remember(KeptSearch("search $it"), firm = true) }
        assertEquals(50, searches.recent.size)
        assertEquals("search 79", searches.recent.first().text)
    }

    @Test
    fun aSavedSearchIsNotAmongTheRecentOnesUntilItIsLetGo() {
        val searches = Searches()
        val invoices = KeptSearch("invoice", filter = "Documents")
        searches.remember(invoices, firm = true)
        assertTrue(searches.toggleSaved(invoices))
        assertTrue(searches.isSaved(invoices))
        assertEquals(emptyList<String>(), texts(searches.recent))

        // Searched for again, it is still not listed twice.
        searches.remember(invoices, firm = true)
        assertEquals(emptyList<String>(), texts(searches.recent))

        assertFalse(searches.toggleSaved(invoices))
        assertEquals(listOf(invoices), searches.recent)
        assertFalse(searches.toggleSaved(KeptSearch("  ")))
    }

    @Test
    fun recentSearchesAreForgottenOneByOneOrAllAtOnce() {
        val searches = Searches()
        for (text in listOf("one", "two", "three")) searches.remember(KeptSearch(text), firm = true)
        searches.toggleSaved(KeptSearch("kept"))
        searches.forget(KeptSearch("two"))
        assertEquals(listOf("three", "one"), texts(searches.recent))
        searches.forgetRecent()
        assertEquals(emptyList<String>(), texts(searches.recent))
        assertEquals(listOf("kept"), texts(searches.saved))
    }

    @Test
    fun searchesOfTheFirstVersionKeepTheKindTheyWereNarrowedDownTo() {
        // As the app wrote them before there were filters to be made.
        val file = temp.newFolder().resolve("searches.json")
        file.writeText(
            """{"saved":[{"text":"holiday","mode":"names","kind":"IMAGES"},{"text":"plain"}],
               "recent":[{"text":"rep","match_case":true,"kind":"DOCUMENTS"},{"text":"all","kind":"ALL"},{"text":"in it","kind":"FOLDERS"}]}""",
        )
        val searches = Searches(file)
        assertEquals(
            listOf(KeptSearch("holiday", mode = SearchMode.NAMES, filter = "Images"), KeptSearch("plain")),
            searches.saved,
        )
        assertEquals(
            listOf(KeptSearch("rep", matchCase = true, filter = "Documents"), KeptSearch("all"), KeptSearch("in it", filter = "Folders")),
            searches.recent,
        )
    }

    @Test
    fun searchesFollowAFilterThatIsCalledSomethingElse() {
        val file = temp.newFolder().resolve("searches.json")
        val searches = Searches(file)
        searches.toggleSaved(KeptSearch("invoice", filter = "Documents"))
        searches.remember(KeptSearch("holiday", filter = "Images"), firm = true)
        searches.remember(KeptSearch("letter", filter = "Documents"), firm = true)
        searches.renameFilter("Documents", "Papers")
        for (now in listOf(searches, Searches(file))) {
            assertEquals(listOf("Papers"), now.saved.map { it.filter })
            assertEquals(listOf("Papers", "Images"), now.recent.map { it.filter })
        }
    }

    @Test
    fun theyAreStillThereTheNextTime() {
        val file = temp.newFolder().resolve("searches.json")
        val first = Searches(file)
        first.remember(KeptSearch("Übersicht", matchCase = true), firm = true)
        first.toggleSaved(KeptSearch("type:image holiday", mode = SearchMode.NAMES, filter = "Images"))

        val second = Searches(file)
        assertEquals(first.recent, second.recent)
        assertEquals(first.saved, second.saved)
        assertTrue(second.recent.single().matchCase)

        // A file that cannot be read is no reason not to start.
        file.writeText("{ not json")
        assertEquals(emptyList<KeptSearch>(), Searches(file).recent)
    }
}

package com.oam.zenithmovies.assistant

import android.util.Log
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import com.oam.zenithmovies.MainActivity
import org.junit.Rule
import org.junit.Test

/**
 * Full 150-query end-to-end evaluation runner executed inside ONE continuous Zenith Assistant chat session
 * on the live Android emulator, emitting structured results to logcat (`ZenithAssistantEval`).
 */
class ZenithAssistantEmulator150Test {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private data class QueryCase(val id: String, val query: String)

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun runFull150QuerySuiteInSingleConversation() {
        // Wait for Home screen & navigate into Zenith Assistant
        composeRule.waitUntil(timeoutMillis = 25_000L) {
            composeRule.onAllNodesWithContentDescription("Zenith Assistant")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Zenith Assistant").performClick()

        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
        }

        val allQueries = buildAllQueries()
        for (qCase in allQueries) {
            sendAndLogTurn(qCase.id, qCase.query)
        }

        // Test 150: 20 consecutive filter changes, then tap UI Clear, then fresh search
        val rapidChanges = listOf(
            "Indonesian horror",
            "Only after 2020",
            "What about Korean?",
            "Comedy movies",
            "Only after 2018",
            "Sort by rating",
            "Latest ones",
            "Science fiction",
            "Before 2015",
            "Japanese movies instead",
            "Horror",
            "Between 2015 and 2022",
            "Underrated ones",
            "Action movies",
            "From India",
            "Only after 2022",
            "Thriller",
            "Top rated",
            "French drama",
            "From the 1990s"
        )
        rapidChanges.forEachIndexed { idx, q ->
            sendAndLogTurn("150.${idx + 1}", q)
        }

        // Tap Clear button in Assistant header
        val clearNodes = composeRule.onAllNodesWithContentDescription("Clear Conversation").fetchSemanticsNodes()
        if (clearNodes.isNotEmpty()) {
            composeRule.onNodeWithContentDescription("Clear Conversation").performClick()
            composeRule.waitForIdle()
            Log.i("ZenithAssistantEval", "TEST #150_CLEAR | action=UI_CLEAR | postMsgState=${readAssistantState()}")
        } else {
            composeRule.onAllNodesWithText("Clear")[0].performClick()
            composeRule.waitForIdle()
            Log.i("ZenithAssistantEval", "TEST #150_CLEAR | action=UI_CLEAR_TEXT | postMsgState=${readAssistantState()}")
        }

        // Fresh search after clearing 20 consecutive filter changes — verify no stale filter leak
        sendAndLogTurn("150.AFTER_CLEAR", "Show me comedy movies.")
    }

    private fun readAssistantState(): String {
        val matcher = SemanticsMatcher("assistant_state") { node ->
            node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)
                ?.any { it.startsWith("assistant_state:") } == true
        }
        val nodes = composeRule.onAllNodes(matcher).fetchSemanticsNodes()
        return nodes.firstOrNull()
            ?.config
            ?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)
            ?.firstOrNull { it.startsWith("assistant_state:") }
            ?: "assistant_state:0:false"
    }

    private fun parseStateCountAndTyping(stateStr: String): Pair<Int, Boolean> {
        val parts = stateStr.split(":")
        val count = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val typing = parts.getOrNull(2)?.toBooleanStrictOrNull() ?: false
        return count to typing
    }

    private fun sendAndLogTurn(id: String, query: String) {
        val (beforeCount, _) = parseStateCountAndTyping(readAssistantState())
        Log.i("ZenithAssistantEval", "CASE_START id=$id | query=\"$query\" | beforeMsgs=$beforeCount")

        val inputNode = composeRule.onNode(hasSetTextAction())
        inputNode.performTextReplacement(query)
        inputNode.performImeAction()

        composeRule.waitUntil(timeoutMillis = 30_000L) {
            val (curCount, typing) = parseStateCountAndTyping(readAssistantState())
            curCount >= beforeCount + 2 && !typing
        }
        composeRule.waitForIdle()
        Log.i("ZenithAssistantEval", "CASE_END id=$id | afterState=${readAssistantState()}")
    }

    private fun <T> androidx.compose.ui.semantics.SemanticsConfiguration.getOrNull(
        key: androidx.compose.ui.semantics.SemanticsPropertyKey<T>
    ): T? = if (contains(key)) get(key) else null

    private fun buildAllQueries(): List<QueryCase> = listOf(
        // Level 1 – Basic queries (1–15)
        QueryCase("1", "Show me horror movies."),
        QueryCase("2", "Recommend some action movies."),
        QueryCase("3", "Give me science fiction movies."),
        QueryCase("4", "Find romantic movies."),
        QueryCase("5", "Show me comedy films."),
        QueryCase("6", "Suggest some thriller movies."),
        QueryCase("7", "Give me animated movies."),
        QueryCase("8", "Show me mystery movies."),
        QueryCase("9", "Find crime movies."),
        QueryCase("10", "Recommend fantasy movies."),
        QueryCase("11", "Show me adventure movies."),
        QueryCase("12", "Give me war movies."),
        QueryCase("13", "Find documentary movies."),
        QueryCase("14", "Show me drama movies."),
        QueryCase("15", "Recommend family-friendly movies."),

        // Level 2 – Genre synonyms and variations (16–25)
        QueryCase("16", "I want something scary."),
        QueryCase("17", "Show me some funny films."),
        QueryCase("18", "Find movies with lots of suspense."),
        QueryCase("19", "I want a love story."),
        QueryCase("20", "Recommend movies about superheroes."),
        QueryCase("21", "Find films about space."),
        QueryCase("22", "Show me movies with ghosts."),
        QueryCase("23", "I want movies about serial killers."),
        QueryCase("24", "Suggest movies with mind-blowing twists."),
        QueryCase("25", "Find movies that are really disturbing."),

        // Level 3 – Country-based discovery (26–40)
        QueryCase("26", "Give me Indonesian horror movies."),
        QueryCase("27", "Show me Korean thrillers."),
        QueryCase("28", "Find Japanese horror films."),
        QueryCase("29", "Recommend Indian action movies."),
        QueryCase("30", "Show me American science fiction movies."),
        QueryCase("31", "Find French romantic movies."),
        QueryCase("32", "Give me Thai horror movies."),
        QueryCase("33", "Show me Spanish mystery movies."),
        QueryCase("34", "Find Chinese martial arts movies."),
        QueryCase("35", "Recommend British crime dramas."),
        QueryCase("36", "Show me Filipino horror movies."),
        QueryCase("37", "Find Turkish romantic dramas."),
        QueryCase("38", "Give me Iranian drama movies."),
        QueryCase("39", "Show me Australian thrillers."),
        QueryCase("40", "Recommend Mexican horror movies."),

        // Level 4 – Release year and date filters (41–55)
        QueryCase("41", "Show me movies from 2024."),
        QueryCase("42", "Find horror movies from 2020."),
        QueryCase("43", "Give me action movies released after 2018."),
        QueryCase("44", "Show me thrillers released before 2010."),
        QueryCase("45", "Find science fiction movies between 2015 and 2023."),
        QueryCase("46", "Recommend the latest horror movies."),
        QueryCase("47", "Show me the oldest movies in my library."),
        QueryCase("48", "Find movies from the last five years."),
        QueryCase("49", "Give me comedy movies from 2019 onwards."),
        QueryCase("50", "Show me movies released between 2000 and 2010."),
        QueryCase("51", "Find movies from the 1990s."),
        QueryCase("52", "Show me movies released in 2025."),
        QueryCase("53", "Give me movies released before 2000."),
        QueryCase("54", "Find the most recent Korean horror movies."),
        QueryCase("55", "Show me action movies from the 1980s."),

        // Level 5 – Multiple filters (56–70)
        QueryCase("56", "Show me Indonesian horror movies released after 2020."),
        QueryCase("57", "Find Korean thrillers from 2018 to 2024."),
        QueryCase("58", "Give me Japanese science fiction movies released before 2015."),
        QueryCase("59", "Show me Indian action movies from 2023."),
        QueryCase("60", "Find American psychological thrillers with good ratings."),
        QueryCase("61", "Recommend Thai supernatural horror movies after 2010."),
        QueryCase("62", "Show me British crime dramas from the 2000s."),
        QueryCase("63", "Find French romantic comedies released after 2015."),
        QueryCase("64", "Give me Chinese historical action movies."),
        QueryCase("65", "Show me Spanish mystery thrillers released after 2020."),
        QueryCase("66", "Find underrated Korean horror movies from the last decade."),
        QueryCase("67", "Show me highly rated Japanese animated fantasy movies."),
        QueryCase("68", "Recommend Indian crime thrillers with strong female leads."),
        QueryCase("69", "Find science fiction movies involving space exploration released after 2015."),
        QueryCase("70", "Show me Indonesian supernatural horror movies between 2010 and 2024."),

        // Level 6 – Actors and directors (71–80)
        QueryCase("71", "Show me movies starring Tom Cruise."),
        QueryCase("72", "Find Leonardo DiCaprio movies."),
        QueryCase("73", "Recommend Christopher Nolan movies."),
        QueryCase("74", "Show me horror movies starring Indian actors."),
        QueryCase("75", "Find movies directed by Steven Spielberg."),
        QueryCase("76", "Show me action movies starring Keanu Reeves."),
        QueryCase("77", "Find movies featuring Robert Downey Jr."),
        QueryCase("78", "Recommend movies directed by James Cameron."),
        QueryCase("79", "Show me movies starring both Brad Pitt and Leonardo DiCaprio."),
        QueryCase("80", "Find Christopher Nolan science fiction movies released after 2010."),

        // Level 7 – Mood-based discovery (81–90)
        QueryCase("81", "I want something that will scare me."),
        QueryCase("82", "Suggest a movie that will keep me on the edge of my seat."),
        QueryCase("83", "I want something mind-bending."),
        QueryCase("84", "Recommend a dark and disturbing movie."),
        QueryCase("85", "Show me something emotional."),
        QueryCase("86", "I want a movie with a shocking ending."),
        QueryCase("87", "Give me something relaxing to watch."),
        QueryCase("88", "Recommend a movie that will make me laugh."),
        QueryCase("89", "I want a creepy movie with supernatural elements."),
        QueryCase("90", "Show me movies that will make me think deeply."),

        // Level 8 – Spelling mistakes and informal language (91–100)
        QueryCase("91", "indonesion horor movies"),
        QueryCase("92", "koreaan thriler films"),
        QueryCase("93", "scifi movies plz"),
        QueryCase("94", "show me japnese horror"),
        QueryCase("95", "i want sum scary movis"),
        QueryCase("96", "recomend me action movis"),
        QueryCase("97", "best psycological thrillers"),
        QueryCase("98", "latest sci fi moviess"),
        QueryCase("99", "korean horor after 2020"),
        QueryCase("100", "find me mind bendng movies"),

        // Level 9 – Complex natural language (101–110)
        QueryCase("101", "I'm in the mood for some really scary Indonesian films from the last five years."),
        QueryCase("102", "Can you find me Korean movies that combine crime, mystery and thriller elements?"),
        QueryCase("103", "I want science fiction movies about artificial intelligence, preferably released after 2015."),
        QueryCase("104", "Show me underrated Japanese horror films that aren't too old."),
        QueryCase("105", "Find movies similar in genre to Interstellar, but with more mystery."),
        QueryCase("106", "I want action movies with excellent fight choreography and less comedy."),
        QueryCase("107", "Recommend psychological thrillers with unexpected endings from any country."),
        QueryCase("108", "Find supernatural horror movies that are based on folklore."),
        QueryCase("109", "Show me movies about survival in space with high audience ratings."),
        QueryCase("110", "Give me some dark fantasy movies with horror elements released between 2010 and 2024."),

        // Level 10 – Conversational memory (Seq A 1–5, Seq B 6–10, Seq C 11–15)
        QueryCase("111(A1)", "Show me Indonesian horror movies."),
        QueryCase("112(A2)", "Only show movies released after 2020."),
        QueryCase("113(A3)", "Sort them by rating."),
        QueryCase("114(A4)", "Show me the oldest first."),
        QueryCase("115(A5)", "Now show Korean movies instead."),
        QueryCase("116(B6)", "Find Japanese thriller movies."),
        QueryCase("117(B7)", "Remove the country filter."),
        QueryCase("118(B8)", "Only show movies released after 2015."),
        QueryCase("119(B9)", "Include horror too."),
        QueryCase("120(B10)", "Clear all filters."),
        QueryCase("120b(C11)", "Show me science fiction movies."),
        QueryCase("120c(C12)", "Only highly rated ones."),
        QueryCase("120d(C13)", "Show movies from the 2020s."),
        QueryCase("120e(C14)", "What about animated ones?"),
        QueryCase("120f(C15)", "Show me more like that."),

        // Level 11 – Ambiguous and incomplete queries (121–130)
        QueryCase("121", "Show me the best movies."),
        QueryCase("122", "Something like horror."),
        QueryCase("123", "Movies from Korea."),
        QueryCase("124", "Give me something recent."),
        QueryCase("125", "Show me movies with good ratings."),
        QueryCase("126", "Find something different."),
        QueryCase("127", "Movies with aliens."),
        QueryCase("128", "Show me old classics."),
        QueryCase("129", "I want something like Nolan."),
        QueryCase("130", "Give me movies that are not boring."),

        // Level 12 – Negative filters and exclusions (131–138)
        QueryCase("131", "Show me horror movies without romance."),
        QueryCase("132", "Find action movies without comedy."),
        QueryCase("133", "Recommend Korean thrillers but exclude movies before 2015."),
        QueryCase("134", "Show me science fiction movies without aliens."),
        QueryCase("135", "Find movies without supernatural elements."),
        QueryCase("136", "Show me English-language horror movies that are not American."),
        QueryCase("137", "Give me action movies except superhero movies."),
        QueryCase("138", "Find highly rated thrillers excluding movies I've already watched."),

        // Level 13 – Ranking and recommendation quality (139–143)
        QueryCase("139", "Show me the top 10 highest-rated horror movies."),
        QueryCase("140", "Find the most popular Korean thrillers."),
        QueryCase("141", "Show me underrated movies with ratings above 7."),
        QueryCase("142", "Recommend hidden gems with fewer votes but high ratings."),
        QueryCase("143", "Show me the best science fiction movies ranked by rating, then popularity."),

        // Level 14 – Stress and edge-case testing (144–148)
        QueryCase("144", "Show me Indonesian Korean Japanese horror thriller science fiction movies from 2010 to 2025."),
        QueryCase("145", "Find horror movies released after 2020 before 2015."),
        QueryCase("146", "Give me movies starring an actor who doesn't exist in my database."),
        QueryCase("147", "Show me every movie in my library matching all available genres."),
        QueryCase("148", "Find a movie with the title \"The\" and show me similar movies.")
    )
}

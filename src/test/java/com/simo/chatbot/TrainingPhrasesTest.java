package com.simo.chatbot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrainingPhrasesTest {

    private static List<IntentClassifier.Example> read(String text) throws Exception {
        return IntentClassifier.readExamples(new BufferedReader(new StringReader(text)), "test.txt");
    }

    private static String refusal(String text) {
        return assertThrows(IllegalArgumentException.class, () -> read(text)).getMessage();
    }

    @Test
    void readsPhrasesAndSkipsCommentsAndBlankLines() throws Exception {
        List<IntentClassifier.Example> examples = read("# comment\n\nbalance\twhat is my balance\n block_card \t lost my card \n");
        assertEquals(List.of(new IntentClassifier.Example("balance", "what is my balance"),
                new IntentClassifier.Example("block_card", "lost my card")), examples);
    }

    @Test
    void lineWithoutATabNamesTheLine() {
        String message = refusal("balance\twhat is my balance\nbalance    how much money do i have\n");
        assertTrue(message.startsWith("test.txt line 2: needs a tab"), message);
        assertTrue(message.contains("turned into spaces"), message);
    }

    @Test
    void badIntentNameIsRefused() {
        assertTrue(refusal("Balance\twhat is my balance").contains("line 1: intent \"Balance\""));
        assertTrue(refusal("\twhat is my balance").contains("intent \"\""));
    }

    @Test
    void phraseWithNothingToLearnIsRefused() {
        assertTrue(refusal("balance\t").contains("line 1: the phrase for balance has no words"));
        assertTrue(refusal("balance\tis it the").contains("\"is it the\""));
    }

    @Test
    void fileWithNoPhrasesIsRefused() {
        assertEquals("test.txt has no training phrases", refusal("# only a comment\n\n"));
    }

    @Test
    void bundledPhrasesOnlyUseIntentsTheBotAnswers() {
        assertEquals(ChatBot.INTENTS, IntentClassifier.fromResource().intents());
    }

    @Test
    void botRefusesAClassifierWithAnIntentItCannotAnswer() {
        IntentClassifier c = new IntentClassifier(List.of(new IntentClassifier.Example("balance", "what is my balance"),
                new IntentClassifier.Example("balnce", "how much money do i have")));
        String message = assertThrows(IllegalArgumentException.class, () -> new ChatBot(c, Bank.demo())).getMessage();
        assertTrue(message.contains("[balnce]"), message);
    }
}

package com.simo.chatbot;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Loads the training phrases and works out what a customer is asking for. */
public class IntentClassifier {

    public record Example(String intent, String text) { }

    private final NaiveBayes model = new NaiveBayes();

    public IntentClassifier(List<Example> examples) {
        for (Example e : examples) model.learn(e.intent(), Tokenizer.tokens(e.text()));
    }

    public static IntentClassifier fromResource() {
        return new IntentClassifier(loadExamples());
    }

    public static List<Example> loadExamples() {
        InputStream in = IntentClassifier.class.getResourceAsStream("/intents.txt");
        if (in == null) throw new IllegalStateException("intents.txt is missing from resources");
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            return readExamples(r, "intents.txt");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Reads training phrases, one "intent&lt;TAB&gt;phrase" per line; blank lines and lines starting with # are skipped.
     * A line the classifier can't learn from is refused with its line number, rather than crashing on it or
     * quietly training on a broken intent name. Editors that turn tabs into spaces are the usual cause.
     */
    public static List<Example> readExamples(BufferedReader in, String source) throws IOException {
        List<Example> out = new ArrayList<>();
        String line;
        int number = 0;
        while ((line = in.readLine()) != null) {
            number++;
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t", 2);
            if (parts.length < 2)
                throw new IllegalArgumentException(where(source, number) + "needs a tab between the intent and the phrase, got \""
                        + line + "\"" + (line.trim().contains(" ") ? " (check the tab wasn't turned into spaces)" : ""));
            String intent = parts[0].trim(), text = parts[1].trim();
            if (!INTENT_NAME.matcher(intent).matches())
                throw new IllegalArgumentException(where(source, number) + "intent \"" + intent
                        + "\" should be lower-case letters and underscores, like block_card");
            if (Tokenizer.tokens(text).isEmpty())
                throw new IllegalArgumentException(where(source, number) + "the phrase for " + intent
                        + " has no words the classifier can learn from" + (text.isEmpty() ? "" : ": \"" + text + "\""));
            out.add(new Example(intent, text));
        }
        if (out.isEmpty()) throw new IllegalArgumentException(source + " has no training phrases");
        return out;
    }

    private static final Pattern INTENT_NAME = Pattern.compile("[a-z]+(_[a-z]+)*");

    private static String where(String source, int line) {
        return source + " line " + line + ": ";
    }

    /** The intents the classifier can predict. */
    public Set<String> intents() {
        return Collections.unmodifiableSet(model.labels());
    }

    public NaiveBayes.Prediction classify(String text) {
        return model.predict(Tokenizer.tokens(text));
    }
}

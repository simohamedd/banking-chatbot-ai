package com.simo.chatbot;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Holds a conversation: classifies each message, fills in missing details over several turns,
 * and asks for confirmation before moving money or blocking a card.
 */
public class ChatBot {

    private static final double MIN_CONFIDENCE = 0.25;
    // A side question asked mid-conversation has to be a clearer match, so a stray reply isn't mistaken for one.
    private static final double SIDE_QUESTION_CONFIDENCE = 0.4;
    private static final java.util.Set<String> SIDE_QUESTIONS = java.util.Set.of("balance", "transactions", "spending", "hours", "payees");
    // Requests that replace whatever the bot was waiting on, like "I lost my card" in the middle of a transfer.
    private static final java.util.Set<String> NEW_REQUESTS = java.util.Set.of("transfer", "block_card", "unblock_card", "goodbye");
    private static final int DEFAULT_TRANSACTIONS = 5;
    private static final int MAX_TRANSACTIONS = 20;
    private static final int DEFAULT_SPENDING_DAYS = 30;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM");

    // A yes or no only counts as a whole word at the start of the reply, so "yusuf" or "now what?" are not answers.
    private static final Pattern YES = Pattern.compile("^(yes|y|yeah|yep|yup|sure|ok|okay|go ahead|confirm(ed)?|do it)\\b.*");
    private static final Pattern NO = Pattern.compile("^(no|n|nope|nah|cancel|stop|don't|do not|not now)\\b.*");

    private final IntentClassifier classifier;
    private final Bank bank;

    // Pending conversation state
    private String pending;
    private String toAccount;
    private BigDecimal amount;

    /** Every intent the bot knows how to answer; the training phrases must not use any other. */
    static final java.util.Set<String> INTENTS = java.util.Set.of("greeting", "goodbye", "balance", "transactions",
            "spending", "hours", "payees", "block_card", "unblock_card", "transfer");

    public ChatBot(IntentClassifier classifier, Bank bank) {
        var unknown = new java.util.TreeSet<>(classifier.intents());
        unknown.removeAll(INTENTS);
        if (!unknown.isEmpty())
            throw new IllegalArgumentException("The training phrases use intents the bot can't answer: " + unknown
                    + ". Known intents are " + new java.util.TreeSet<>(INTENTS));
        this.classifier = classifier;
        this.bank = bank;
    }

    public String reply(String message) {
        String text = message.trim();
        if (text.isEmpty()) return "Sorry, I didn't catch that.";

        NaiveBayes.Prediction p = classifier.classify(text);

        if (pending != null) {
            if (isSideQuestion(text, p)) return answer(p.label(), text) + "\n" + pendingQuestion();
            if (isNewRequest(text, p)) {
                String dropped = droppedPending();
                clear();
                return dropped + " " + respond(p.label(), text);
            }
            String r = continuePending(text);
            if (r != null) return r;
        }

        if (p.confidence() < MIN_CONFIDENCE) {
            return "I'm not sure I understood. I can check your balance, show recent transactions, "
                    + "add up your spending, make a transfer, list your saved payees, block or unblock a card, or tell you branch opening hours.";
        }
        return respond(p.label(), text);
    }

    private String respond(String intent, String text) {
        return switch (intent) {
            case "greeting" -> "Hello! How can I help with your account today?";
            case "goodbye" -> "Thanks for banking with us. Goodbye!";
            case "balance", "transactions", "spending", "hours", "payees" -> answer(intent, text);
            case "block_card" -> {
                if (bank.cardBlocked()) yield "Your card is already blocked.";
                pending = "block";
                yield "I can block your card now. You won't be able to use it until a replacement arrives. Shall I go ahead? (yes/no)";
            }
            case "unblock_card" -> {
                if (!bank.cardBlocked()) yield "Your card isn't blocked, so there's nothing to undo.";
                pending = "unblock";
                yield "Glad you found it. Shall I unblock your card so you can use it again? (yes/no)";
            }
            case "transfer" -> startTransfer(text);
            default -> "I'm not sure how to help with that yet.";
        };
    }

    /** Answers a question that only reads information, so it is safe to answer mid-conversation. */
    private String answer(String intent, String text) {
        return switch (intent) {
            case "balance" -> "Your balance is " + Money.format(bank.balance()) + ".";
            case "transactions" -> transactions(text);
            case "spending" -> spending(text);
            case "hours" -> "Branches are open Monday to Friday 9am to 5pm, and Saturday 9am to 1pm. They're closed on Sundays.";
            case "payees" -> payees();
            default -> throw new IllegalArgumentException(intent);
        };
    }

    /** Lists recent payments, as many as the customer asked for ("my last 3 transactions") up to a limit. */
    private String transactions(String text) {
        var asked = Entities.transactionCount(text);
        int n = asked.map(c -> Math.min(c, MAX_TRANSACTIONS)).orElse(DEFAULT_TRANSACTIONS);
        var list = bank.recent(n);
        if (list.isEmpty()) return "You don't have any transactions yet.";
        String heading = asked.isEmpty() ? "Your recent transactions:"
                : list.size() == 1 ? "Your last transaction:"
                : "Your last " + list.size() + " transactions:";
        if (asked.isPresent() && asked.get() > MAX_TRANSACTIONS)
            heading = "I can show up to " + MAX_TRANSACTIONS + " at a time. " + heading;
        // Size the description column to the longest one shown, so long ones like "Transfer to Yusuf (flatmate)"
        // don't push their amount out of line with the rest.
        int width = list.stream().mapToInt(t -> t.description().length()).max().orElse(0);
        String row = "  %-7s %-" + width + "s  %s%s";
        return heading + "\n" + list.stream()
                .map(t -> String.format(row, t.date().format(DAY), t.description(),
                        t.amount().signum() < 0 ? "-" : "+", Money.format(t.amount().abs())))
                .collect(Collectors.joining("\n"));
    }

    /** Adds up what went out over the period asked for ("this week", "last 14 days"), the last 30 days by default. */
    private String spending(String text) {
        LocalDate today = LocalDate.now();
        var period = Entities.spendingPeriod(text, today).orElse(new Entities.Period(
                today.minusDays(DEFAULT_SPENDING_DAYS - 1), "in the last " + DEFAULT_SPENDING_DAYS + " days"));
        var s = bank.spendingSince(period.from());
        String reply = s.payments() == 0 ? "You haven't spent anything " + period.label() + "."
                : "You've spent " + Money.format(s.out()) + " " + period.label() + " across " + s.payments()
                        + (s.payments() == 1 ? " payment." : " payments.");
        if (s.in().signum() > 0) reply += " " + Money.format(s.in()) + " came in over the same time.";
        return reply;
    }

    /** Lists saved payees with their account numbers, so the customer knows who they can pay by name. */
    private String payees() {
        var saved = bank.payees();
        if (saved.isEmpty()) return "You don't have any saved payees yet. You can still send money to any 8-digit account number.";
        return "Your saved payees:\n" + saved.entrySet().stream()
                .map(e -> "  " + e.getValue() + " (" + e.getKey() + ")")
                .collect(Collectors.joining("\n"));
    }

    /**
     * True when a reply to a pending question is really a quick question of its own, like "what's my balance?".
     * Yes/no answers and replies carrying an amount, account or payee are always treated as answers.
     */
    private boolean isSideQuestion(String text, NaiveBayes.Prediction p) {
        if (!SIDE_QUESTIONS.contains(p.label()) || p.confidence() < SIDE_QUESTION_CONFIDENCE) return false;
        if (isYes(text) || isNo(text)) return false;
        // "show my last 3 transactions" asks for three transactions, it doesn't give a £3 amount.
        // Likewise "how much did I spend in the last 7 days?" gives a period, not £7.
        String rest = switch (p.label()) {
            case "transactions" -> Entities.withoutTransactionCount(text);
            case "spending" -> Entities.withoutPeriod(text);
            default -> text;
        };
        return Entities.amount(rest).isEmpty() && Entities.account(rest).isEmpty()
                && bank.payeeMentionedIn(rest).isEmpty();
    }

    /**
     * True when a reply to a pending question is a different request altogether, so the bot should drop what it
     * was doing and handle that instead. Yes/no answers never count, and while a transfer is pending a reply
     * carrying an amount, account or payee is an answer to it.
     */
    private boolean isNewRequest(String text, NaiveBayes.Prediction p) {
        if (!NEW_REQUESTS.contains(p.label()) || p.confidence() < SIDE_QUESTION_CONFIDENCE) return false;
        if (isYes(text) || isNo(text)) return false;
        boolean inTransfer = pending.startsWith("transfer");
        if (inTransfer && p.label().equals("transfer")) return false;
        if (pending.equals("block") && p.label().equals("block_card")) return false;
        if (pending.equals("unblock") && p.label().equals("unblock_card")) return false;
        return !inTransfer || (Entities.amount(text).isEmpty() && Entities.account(text).isEmpty()
                && bank.payeeMentionedIn(text).isEmpty());
    }

    /** What the bot says about the request it is dropping. */
    private String droppedPending() {
        return switch (pending) {
            case "block" -> "OK, I've left your card active.";
            case "unblock" -> "OK, your card stays blocked.";
            default -> "OK, I've cancelled that transfer.";
        };
    }

    /** The question the bot is waiting on, repeated after answering a side question. */
    private String pendingQuestion() {
        return switch (pending) {
            case "block" -> "Shall I still block your card? (yes/no)";
            case "unblock" -> "Shall I still unblock your card? (yes/no)";
            case "transfer" -> toAccount == null
                    ? "Who should I send it to? Give a saved payee's name or an 8-digit account number."
                    : "How much would you like to send to " + bank.payeeName(toAccount) + "?";
            case "transfer-confirm" -> confirmQuestion();
            default -> "";
        };
    }

    private String startTransfer(String text) {
        pending = "transfer";
        toAccount = Entities.account(text).or(() -> bank.payeeMentionedIn(text)).orElse(null);
        amount = Entities.amount(text).orElse(null);
        return accountLengthProblem(text) + nextTransferQuestion();
    }

    /**
     * Explains a number that looks like an account number with the wrong number of digits, when no
     * recipient could be read from the reply. Empty otherwise.
     */
    private String accountLengthProblem(String text) {
        if (Entities.account(text).isPresent() || bank.payeeMentionedIn(text).isPresent()) return "";
        return Entities.wrongLengthAccount(text)
                .map(n -> "Account numbers have 8 digits, but " + n + " has " + n.length() + ". ")
                .orElse("");
    }

    private String nextTransferQuestion() {
        // Check each detail as soon as we have it, and ask again for just that one if it won't work.
        String problem = "";
        if (toAccount != null) {
            var p = bank.recipientProblem(toAccount);
            if (p.isPresent()) { problem = p.get() + ". "; toAccount = null; }
        }
        if (amount != null) {
            var p = bank.amountProblem(amount);
            if (p.isPresent()) { problem += p.get() + ". "; amount = null; }
        }
        if (toAccount == null) return problem + "Who should I send it to? Give a saved payee's name or an 8-digit account number.";
        if (amount == null) return problem + "How much would you like to send to " + bank.payeeName(toAccount) + "?";
        pending = "transfer-confirm";
        return confirmQuestion();
    }

    /**
     * Asks to confirm the transfer. Money sent to a mistyped account number is hard to get back, so an
     * account that isn't a saved payee gets a reminder to check it first.
     */
    private String confirmQuestion() {
        String question = "Send " + Money.format(amount) + " to " + bank.payeeName(toAccount) + "?";
        if (!bank.isSavedPayee(toAccount))
            question += " That account isn't one of your saved payees, so please check the number is right.";
        return question + " (yes/no)";
    }

    private String continuePending(String text) {
        boolean yes = isYes(text);
        boolean no = isNo(text);
        switch (pending) {
            case "block" -> {
                if (yes) { bank.blockCard(); clear(); return "Done. Your card is blocked and a replacement will arrive in 3 to 5 working days."; }
                if (no) { clear(); return "OK, I've left your card active."; }
                return "Please answer yes or no: shall I block your card?";
            }
            case "unblock" -> {
                if (yes) { bank.unblockCard(); clear(); return "Done. Your card is active again."; }
                if (no) { clear(); return "OK, your card stays blocked."; }
                return "Please answer yes or no: shall I unblock your card?";
            }
            case "transfer" -> {
                if (no) { clear(); return "OK, I've cancelled that transfer."; }
                // Fill in whatever is still missing, so "£50 to Yusuf" answers both questions at once.
                String hint = toAccount == null ? accountLengthProblem(text) : "";
                if (toAccount == null) toAccount = Entities.account(text).or(() -> bank.payeeMentionedIn(text)).orElse(null);
                if (amount == null) amount = Entities.amount(text).orElse(null);
                return hint + nextTransferQuestion();
            }
            case "transfer-confirm" -> {
                // A different amount or recipient corrects the transfer ("make it £30", "no, send it to Yusuf"),
                // even after a yes, so "yes but make it £30" never sends the old amount.
                if (changesTransfer(text)) {
                    pending = "transfer";
                    return nextTransferQuestion();
                }
                String hint = accountLengthProblem(text);
                if (!hint.isEmpty()) return hint + confirmQuestion();
                if (yes) {
                    try {
                        bank.transfer(toAccount, amount);
                        String done = "Sent " + Money.format(amount) + " to " + bank.payeeName(toAccount)
                                + ". Your new balance is " + Money.format(bank.balance()) + ".";
                        clear();
                        return done;
                    } catch (IllegalArgumentException e) {
                        clear();
                        return "I couldn't make that transfer: " + e.getMessage() + ".";
                    }
                }
                if (no) { clear(); return "OK, I've cancelled that transfer."; }
                return "Please answer yes or no: send " + Money.format(amount) + " to " + bank.payeeName(toAccount) + "?";
            }
            default -> { clear(); return null; }
        }
    }

    /**
     * Takes any amount or recipient in the reply that differs from the pending transfer, and says whether
     * anything changed. Repeating the same details ("yes, £20 to Yusuf") changes nothing.
     */
    private boolean changesTransfer(String text) {
        String newTo = Entities.account(text).or(() -> bank.payeeMentionedIn(text)).orElse(null);
        BigDecimal newAmount = Entities.amount(text).orElse(null);
        boolean changed = false;
        if (newTo != null && !newTo.equals(toAccount)) { toAccount = newTo; changed = true; }
        if (newAmount != null && newAmount.compareTo(amount) != 0) { amount = newAmount; changed = true; }
        return changed;
    }

    static boolean isYes(String text) {
        return YES.matcher(normalise(text)).matches();
    }

    static boolean isNo(String text) {
        return NO.matcher(normalise(text)).matches();
    }

    private static String normalise(String text) {
        return text.trim().toLowerCase(Locale.UK).replace('\u2019', '\'');
    }

    private void clear() {
        pending = null;
        toAccount = null;
        amount = null;
    }
}

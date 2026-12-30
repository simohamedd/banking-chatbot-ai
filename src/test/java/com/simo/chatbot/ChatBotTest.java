package com.simo.chatbot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChatBotTest {

    private ChatBot bot;
    private Bank bank;

    @BeforeEach
    void setUp() {
        bank = Bank.demo();
        bot = new ChatBot(IntentClassifier.fromResource(), bank);
    }

    @Test
    void classifiesPhrasesItHasNeverSeen() {
        IntentClassifier c = IntentClassifier.fromResource();
        Map<String, String> unseen = Map.of(
                "how much money is in my account right now", "balance",
                "please send £40 to 87654321", "transfer",
                "my card has been stolen", "block_card",
                "show what i spent recently", "transactions",
                "when does the branch open on saturday", "hours",
                "hello there", "greeting",
                "ok thanks bye", "goodbye",
                "how much did i spend this month?", "spending");
        unseen.forEach((text, intent) -> assertEquals(intent, c.classify(text).label(), text));
    }

    @Test
    void leaveOneOutAccuracyIsHigh() {
        List<IntentClassifier.Example> all = IntentClassifier.loadExamples();
        int correct = 0;
        for (int i = 0; i < all.size(); i++) {
            List<IntentClassifier.Example> rest = new ArrayList<>(all);
            IntentClassifier.Example held = rest.remove(i);
            if (new IntentClassifier(rest).classify(held.text()).label().equals(held.intent())) correct++;
        }
        double acc = (double) correct / all.size();
        assertTrue(acc > 0.8, "leave-one-out accuracy " + acc);
    }

    @Test
    void extractsAmountsAndAccounts() {
        assertEquals(Optional.of("12345678"), Entities.account("send 20 to 12345678"));
        assertEquals(Optional.of(new BigDecimal("20.00")), Entities.amount("send 20 to 12345678"));
        assertEquals(Optional.of(new BigDecimal("15.50")), Entities.amount("pay £15.50 please"));
        assertEquals(Optional.of(new BigDecimal("30.00")), Entities.amount("30 quid"));
        assertEquals(Optional.empty(), Entities.amount("send money to 12345678"));
    }

    @Test
    void showsAsManyTransactionsAsAskedFor() {
        String r = bot.reply("show my last 2 transactions");
        assertTrue(r.startsWith("Your last 2 transactions:"), r);
        assertTrue(r.contains("Tesco") && r.contains("Salary") && !r.contains("Netflix"), r);
        r = bot.reply("last 10 payments");
        assertTrue(r.startsWith("Your last 4 transactions:") && r.contains("Netflix"), r);
        r = bot.reply("show my last 50 transactions");
        assertTrue(r.startsWith("I can show up to 20 at a time."), r);
        assertTrue(bot.reply("show my recent transactions").startsWith("Your recent transactions:"));
    }

    @Test
    void saysSoWhenThereAreNoTransactions() {
        ChatBot fresh = new ChatBot(IntentClassifier.fromResource(), new Bank("10203040", new BigDecimal("0.00")));
        assertEquals("You don't have any transactions yet.", fresh.reply("show my recent transactions"));
    }

    @Test
    void transactionAmountsLineUpWhenADescriptionIsLong() {
        bot.reply("send £20 to 99887766");
        bot.reply("yes");
        String[] rows = bot.reply("show my transactions").split("\n");
        assertTrue(rows[1].contains("Transfer to account 99887766  -£20.00"), rows[1]);
        int column = rows[1].indexOf("-£");
        for (int i = 2; i < rows.length; i++) {
            int sign = Math.max(rows[i].indexOf("-£"), rows[i].indexOf("+£"));
            assertEquals(column, sign, rows[i]);
        }
    }

    @Test
    void listsTodaysTransfersNewestFirst() {
        bank.transfer("12345678", new BigDecimal("1.00"));
        bank.transfer("87654321", new BigDecimal("2.00"));
        List<Bank.Payment> recent = bank.recent(3);
        assertEquals("Transfer to Yusuf (flatmate)", recent.get(0).description());
        assertEquals("Transfer to Savings pot", recent.get(1).description());
        assertEquals("Tesco", recent.get(2).description());

        String r = bot.reply("show my last 1 transaction");
        assertTrue(r.startsWith("Your last transaction:") && r.contains("Yusuf") && !r.contains("Savings pot"), r);
    }

    @Test
    void transferAsksForMissingDetailsThenConfirms() {
        assertTrue(bot.reply("I want to send some money").contains("Who should I send it to"));
        assertTrue(bot.reply("12345678").contains("How much"));
        assertTrue(bot.reply("£50").contains("Send £50.00 to Savings pot?"));
        assertTrue(bot.reply("yes").contains("new balance is £1,200.00"));
        assertEquals(new BigDecimal("1200.00"), bank.balance());
    }

    @Test
    void transferCanBeCancelledAndChecksFunds() {
        bot.reply("transfer £20 to 87654321");
        assertTrue(bot.reply("no").contains("cancelled"));
        assertEquals(new BigDecimal("1250.00"), bank.balance());

        assertTrue(bot.reply("send £5000 to 87654321").contains("You only have £1,250.00 available"));
        assertTrue(bot.reply("£20").contains("Send £20.00 to Yusuf (flatmate)?"));
    }

    @Test
    void asksAgainForADetailThatWontWorkAndKeepsTheRest() {
        String r = bot.reply("send £5000 to Yusuf");
        assertTrue(r.contains("You only have £1,250.00 available. How much would you like to send to Yusuf (flatmate)?"), r);
        r = bot.reply("£0");
        assertTrue(r.contains("more than £0. How much would you like to send"), r);
        assertTrue(bot.reply("£100").contains("Send £100.00 to Yusuf (flatmate)?"));
        bot.reply("no");

        r = bot.reply("send £20 to 10203040");
        assertTrue(r.contains("That's your own account. Who should I send it to?"), r);
        assertTrue(bot.reply("12345678").contains("Send £20.00 to Savings pot?"));
        assertTrue(bot.reply("yes").contains("new balance is £1,230.00"));
    }

    @Test
    void showsLargeAmountsWithThousandsSeparators() {
        ChatBot rich = new ChatBot(IntentClassifier.fromResource(), new Bank("10203040", new BigDecimal("25000.00")));
        assertEquals("Your balance is £25,000.00.", rich.reply("what's my balance"));
        assertTrue(rich.reply("send £1,500 to 12345678").contains("Send £1,500.00 to account 12345678?"));
        assertTrue(rich.reply("yes").contains("Your new balance is £23,500.00."));
        String r = rich.reply("show my last 1 transaction");
        assertTrue(r.contains("Transfer to account 12345678") && r.endsWith("-£1,500.00"), r);
        assertTrue(rich.reply("send £30,000 to 12345678").contains("You only have £23,500.00 available"));
    }

    @Test
    void theAmountOrPayeeCanBeChangedAtTheConfirmationStep() {
        assertTrue(bot.reply("send £20 to 12345678").contains("Send £20.00 to Savings pot?"));
        assertTrue(bot.reply("make it £30").contains("Send £30.00 to Savings pot?"));
        assertTrue(bot.reply("actually send it to Yusuf").contains("Send £30.00 to Yusuf (flatmate)?"));
        assertTrue(bot.reply("no, £25 to 12345678").contains("Send £25.00 to Savings pot?"));
        assertEquals(new BigDecimal("1250.00"), bank.balance());
        assertTrue(bot.reply("yes").contains("Sent £25.00 to Savings pot"));
        assertEquals(new BigDecimal("1225.00"), bank.balance());
    }

    @Test
    void aYesWithADifferentAmountAsksAgainInsteadOfSending() {
        bot.reply("send £20 to Yusuf");
        assertTrue(bot.reply("yes but make it £40").contains("Send £40.00 to Yusuf (flatmate)?"));
        assertEquals(new BigDecimal("1250.00"), bank.balance());
        assertTrue(bot.reply("yes, £40 to Yusuf").contains("Sent £40.00 to Yusuf (flatmate)"));
        assertEquals(new BigDecimal("1210.00"), bank.balance());

        bot.reply("send £20 to Yusuf");
        assertTrue(bot.reply("no, don't send £20 to Yusuf").contains("cancelled"));
        assertEquals(new BigDecimal("1210.00"), bank.balance());
    }

    @Test
    void aCorrectionAtTheConfirmationStepIsStillChecked() {
        bot.reply("send £20 to Yusuf");
        String r = bot.reply("make it £5000");
        assertTrue(r.contains("You only have") && r.endsWith("How much would you like to send to Yusuf (flatmate)?"), r);
        assertTrue(bot.reply("£50").contains("Send £50.00 to Yusuf (flatmate)?"));
        r = bot.reply("send it to 10203040 instead");
        assertTrue(r.contains("That's your own account. Who should I send it to?"), r);
        assertTrue(bot.reply("savings").contains("Send £50.00 to Savings pot?"));
    }

    @Test
    void blocksCardOnlyAfterConfirmation() {
        assertTrue(bot.reply("I lost my card").contains("Shall I go ahead"));
        assertTrue(!bank.cardBlocked());
        bot.reply("yes");
        assertTrue(bank.cardBlocked());
    }

    @Test
    void admitsWhenItDoesNotUnderstand() {
        assertTrue(bot.reply("xyzzy plugh").contains("not sure"));
    }

    @Test
    void transfersToASavedPayeeByName() {
        assertTrue(bot.reply("send £20 to Yusuf").contains("Send £20.00 to Yusuf (flatmate)?"));
        bot.reply("yes");
        assertEquals(new BigDecimal("1230.00"), bank.balance());

        assertTrue(bot.reply("transfer some money").contains("Who should I send it to"));
        assertTrue(bot.reply("my savings pot").contains("How much would you like to send to Savings pot?"));
    }

    @Test
    void aReplyCanGiveThePayeeAndTheAmountTogether() {
        assertTrue(bot.reply("I want to send some money").contains("Who should I send it to"));
        assertTrue(bot.reply("£50 to Yusuf").contains("Send £50.00 to Yusuf (flatmate)?"));
        assertTrue(bot.reply("yes").contains("new balance is £1,200.00"));

        assertTrue(bot.reply("send money").contains("Who should I send it to"));
        assertTrue(bot.reply("30 quid to 12345678").contains("Send £30.00 to Savings pot?"));
    }

    @Test
    void unblocksAFoundCardAfterConfirmation() {
        assertTrue(bot.reply("unblock my card").contains("isn't blocked"));
        bot.reply("my card was stolen");
        bot.reply("yes");
        assertTrue(bank.cardBlocked());
        assertTrue(bot.reply("good news, I found my card").contains("Shall I unblock"));
        assertTrue(bank.cardBlocked());
        assertTrue(bot.reply("yes").contains("active again"));
        assertTrue(!bank.cardBlocked());
    }

    @Test
    void onlyAWholeWordYesConfirmsATransfer() {
        assertTrue(bot.reply("send £20 to 12345678").contains("Send £20.00 to Savings pot?"));
        // "yusuf" is not a yes; it names a saved payee, so the bot asks to confirm the new recipient instead.
        assertTrue(bot.reply("yusuf").contains("Send £20.00 to Yusuf (flatmate)? (yes/no)"));
        assertTrue(bot.reply("nathan").contains("Please answer yes or no"));
        assertEquals(new BigDecimal("1250.00"), bank.balance());
        assertTrue(bot.reply("Yes please").contains("new balance is £1,230.00"));
    }

    @Test
    void anUnclearReplyDoesNotCancelAHalfFinishedTransfer() {
        assertTrue(bot.reply("I want to send some money").contains("Who should I send it to"));
        assertTrue(bot.reply("now what?").contains("Who should I send it to"));
        assertTrue(bot.reply("not now").contains("cancelled"));
    }

    @Test
    void recognisesYesAndNoAsWholeWords() {
        for (String s : List.of("yes", "Y", "yes please", "OK, go ahead", "okay", "sure!", "yep", "confirm"))
            assertTrue(ChatBot.isYes(s), s);
        for (String s : List.of("yusuf", "yesterday", "your balance", "okey dokey", "sur", "no"))
            assertTrue(!ChatBot.isYes(s), s);
        for (String s : List.of("no", "N", "no thanks", "nope", "cancel it", "don't", "don\u2019t", "not now"))
            assertTrue(ChatBot.isNo(s), s);
        for (String s : List.of("nathan", "now", "netflix", "nothing else", "yes"))
            assertTrue(!ChatBot.isNo(s), s);
    }

    @Test
    void answersAQuickQuestionWithoutLosingTheTransfer() {
        assertTrue(bot.reply("send £20 to 12345678").contains("Send £20.00 to Savings pot?"));
        String r = bot.reply("your balance first?");
        assertTrue(r.contains("Your balance is £1,250.00."), r);
        assertTrue(r.endsWith("Send £20.00 to Savings pot? (yes/no)"), r);
        assertEquals(new BigDecimal("1250.00"), bank.balance());
        assertTrue(bot.reply("yes").contains("new balance is £1,230.00"));

        assertTrue(bot.reply("I want to send some money").contains("Who should I send it to"));
        r = bot.reply("when do you open?");
        assertTrue(r.contains("Monday to Friday") && r.endsWith("8-digit account number."), r);
        assertTrue(bot.reply("Yusuf").contains("How much would you like to send to Yusuf (flatmate)?"));
        r = bot.reply("show my transactions");
        assertTrue(r.contains("Transfer to Savings pot") && r.endsWith("send to Yusuf (flatmate)?"), r);
        assertTrue(bot.reply("£10").contains("Send £10.00 to Yusuf (flatmate)?"));
    }

    @Test
    void askingForSomeTransactionsMidTransferIsNotAnAmount() {
        assertTrue(bot.reply("send money to Yusuf").contains("How much would you like to send to Yusuf (flatmate)?"));
        String r = bot.reply("show my last 3 transactions");
        assertTrue(r.startsWith("Your last 3 transactions:"), r);
        assertTrue(r.endsWith("How much would you like to send to Yusuf (flatmate)?"), r);

        assertTrue(bot.reply("£20").contains("Send £20.00 to Yusuf (flatmate)?"));
        r = bot.reply("what were my last 2 payments?");
        assertTrue(r.startsWith("Your last 2 transactions:"), r);
        assertTrue(r.endsWith("Send £20.00 to Yusuf (flatmate)? (yes/no)"), r);
        assertTrue(bot.reply("yes").contains("Sent £20.00 to Yusuf (flatmate)"));
        assertEquals(new BigDecimal("1230.00"), bank.balance());
    }

    @Test
    void aQuickQuestionKeepsACardRequestPending() {
        bot.reply("I lost my card");
        String r = bot.reply("what's my balance");
        assertTrue(r.contains("Your balance is") && r.endsWith("Shall I still block your card? (yes/no)"), r);
        assertTrue(!bank.cardBlocked());
        bot.reply("yes");
        assertTrue(bank.cardBlocked());
    }

    @Test
    void aNewRequestReplacesAHalfFinishedTransfer() {
        assertTrue(bot.reply("I want to send some money").contains("Who should I send it to"));
        String r = bot.reply("actually I lost my card");
        assertTrue(r.startsWith("OK, I've cancelled that transfer.") && r.endsWith("Shall I go ahead? (yes/no)"), r);
        bot.reply("yes");
        assertTrue(bank.cardBlocked());

        assertTrue(bot.reply("send £20 to 12345678").contains("Send £20.00 to Savings pot?"));
        r = bot.reply("my card was stolen");
        assertTrue(r.startsWith("OK, I've cancelled that transfer. Your card is already blocked."), r);
        assertTrue(bot.reply("yes").startsWith("I'm not sure I understood"));
        assertEquals(new BigDecimal("1250.00"), bank.balance());
    }

    @Test
    void aNewRequestReplacesAPendingCardRequest() {
        bot.reply("I lost my card");
        String r = bot.reply("send £20 to Yusuf");
        assertTrue(r.startsWith("OK, I've left your card active.") && r.endsWith("Send £20.00 to Yusuf (flatmate)? (yes/no)"), r);
        assertTrue(bot.reply("yes").contains("new balance is £1,230.00"));
        assertTrue(!bank.cardBlocked());

        bot.reply("I lost my card");
        r = bot.reply("thanks bye");
        assertTrue(r.equals("OK, I've left your card active. Thanks for banking with us. Goodbye!"), r);
        assertTrue(!bank.cardBlocked());
    }

    @Test
    void transferDetailsAreStillAnswersNotNewRequests() {
        assertTrue(bot.reply("I want to send some money").contains("Who should I send it to"));
        assertTrue(bot.reply("send it to yusuf").contains("How much would you like to send to Yusuf (flatmate)?"));
        assertTrue(bot.reply("send 15 quid").contains("Send £15.00 to Yusuf (flatmate)?"));
        bot.reply("I lost my card");
        assertTrue(bot.reply("block my card").contains("Please answer yes or no"));
        assertTrue(bot.reply("yes").startsWith("Done. Your card is blocked"));
    }

    @Test
    void listsSavedPayees() {
        for (String q : List.of("who are my payees?", "show my saved payees", "who can I pay?")) {
            String r = bot.reply(q);
            assertEquals("Your saved payees:\n  Savings pot (12345678)\n  Yusuf (flatmate) (87654321)", r, q);
        }
        ChatBot fresh = new ChatBot(IntentClassifier.fromResource(), new Bank("10203040", new BigDecimal("0.00")));
        assertTrue(fresh.reply("list my payees").startsWith("You don't have any saved payees yet."));
    }

    @Test
    void listsPayeesWithoutLosingTheTransfer() {
        assertTrue(bot.reply("I want to send £25").contains("Who should I send it to"));
        String r = bot.reply("who are my payees?");
        assertTrue(r.startsWith("Your saved payees:") && r.contains("Yusuf (flatmate) (87654321)"), r);
        assertTrue(r.endsWith("8-digit account number."), r);
        assertTrue(bot.reply("Yusuf").contains("Send £25.00 to Yusuf (flatmate)?"));
        assertTrue(bot.reply("yes").contains("new balance is £1,225.00"));
    }

    @Test
    void warnsBeforeSendingToAnAccountThatIsNotASavedPayee() {
        String r = bot.reply("send £20 to 11112222");
        assertEquals("Send £20.00 to account 11112222? That account isn't one of your saved payees, "
                + "so please check the number is right. (yes/no)", r);
        // The reminder comes back when the question is repeated after a side question.
        r = bot.reply("what's my balance?");
        assertTrue(r.endsWith("isn't one of your saved payees, so please check the number is right. (yes/no)"), r);
        assertTrue(bot.reply("yes").contains("Sent £20.00 to account 11112222"));

        // Saved payees, by name or by number, are confirmed without the reminder.
        r = bot.reply("send £10 to 87654321");
        assertEquals("Send £10.00 to Yusuf (flatmate)? (yes/no)", r);
        assertTrue(bank.isSavedPayee("87654321"));
        assertFalse(bank.isSavedPayee("11112222"));
    }

    @Test
    void explainsAnAccountNumberWithTheWrongNumberOfDigits() {
        String r = bot.reply("send £20 to 1234567");
        assertEquals("Account numbers have 8 digits, but 1234567 has 7. "
                + "Who should I send it to? Give a saved payee's name or an 8-digit account number.", r);
        r = bot.reply("123456789");
        assertTrue(r.startsWith("Account numbers have 8 digits, but 123456789 has 9. Who should I send it to?"), r);
        r = bot.reply("12345678");
        assertTrue(r.startsWith("Send £20.00 to Savings pot?"), r);

        // At the confirmation step the transfer isn't changed or sent, and the question is asked again.
        r = bot.reply("yes, but send it to 1122334");
        assertEquals("Account numbers have 8 digits, but 1122334 has 7. Send £20.00 to Savings pot? (yes/no)", r);
        assertEquals(new BigDecimal("1250.00"), bank.balance());
        assertTrue(bot.reply("yes").contains("Sent £20.00 to Savings pot"));
    }

    @Test
    void addsUpSpendingOverTheLast30DaysByDefault() {
        assertEquals("You've spent £48.97 in the last 30 days across 3 payments. £2,100.00 came in over the same time.",
                bot.reply("how much have I spent?"));
    }

    @Test
    void addsUpSpendingOverThePeriodAskedFor() {
        // Only Tesco, from yesterday; the salary two days ago is outside the period.
        assertEquals("You've spent £32.18 in the last 2 days across 1 payment.",
                bot.reply("how much did I spend in the last 2 days?"));
        assertEquals("You haven't spent anything today.", bot.reply("what have I spent today"));
        bot.reply("send £20 to Yusuf");
        bot.reply("yes");
        assertEquals("You've spent £20.00 today across 1 payment.", bot.reply("how much have I spent today?"));
    }

    @Test
    void spendingQuestionMidTransferKeepsTheTransferGoing() {
        bot.reply("send money to Yusuf");
        String r = bot.reply("how much did I spend in the last 7 days?");
        assertTrue(r.startsWith("You've spent £48.97 in the last 7 days across 3 payments."), r);
        assertTrue(r.endsWith("How much would you like to send to Yusuf (flatmate)?"), r);
        assertTrue(bot.reply("£15").contains("Send £15.00 to Yusuf (flatmate)?"));
    }
}

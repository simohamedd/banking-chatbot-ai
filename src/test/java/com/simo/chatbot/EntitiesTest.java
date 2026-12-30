package com.simo.chatbot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EntitiesTest {

    private static Optional<BigDecimal> money(String value) {
        return Optional.of(new BigDecimal(value));
    }

    @Test
    void readsAmountsWithThousandsSeparatorsInFull() {
        assertEquals(money("1000.00"), Entities.amount("send £1,000 to Yusuf"));
        assertEquals(money("1250.00"), Entities.amount("1,250 pounds"));
        assertEquals(money("2500.50"), Entities.amount("pay 2,500.50 to 12345678"));
        assertEquals(money("12500.75"), Entities.amount("£12,500.75"));
        assertEquals(money("1000000.00"), Entities.amount("£ 1,000,000 please"));
        assertEquals(money("3000.00"), Entities.amount("3,000 quid"));
    }

    @Test
    void groupedAmountIsNeverMistakenForAnAccountNumber() {
        assertEquals(money("12345678.00"), Entities.amount("£12,345,678"));
        assertEquals(Optional.of("87654321"), Entities.account("send £1,000 to 87654321"));
        assertEquals(money("1000.00"), Entities.amount("send £1,000 to 87654321"));
    }

    @Test
    void commasThatAreNotThousandsSeparatorsStillSplitNumbers() {
        assertEquals(money("20.00"), Entities.amount("20, 30"));
        assertEquals(money("20.00"), Entities.amount("£20,30"));
        assertEquals(money("1.00"), Entities.amount("£1,0000"));
    }

    @Test
    void plainAmountsAndAccountsWorkAsBefore() {
        assertEquals(money("20.00"), Entities.amount("send 20 to 12345678"));
        assertEquals(money("15.50"), Entities.amount("pay £15.50 please"));
        assertEquals(money("1000.00"), Entities.amount("£1000"));
        assertEquals(Optional.empty(), Entities.amount("send money to 12345678"));
    }

    @Test
    void readsHowManyTransactionsWereAskedFor() {
        assertEquals(Optional.of(3), Entities.transactionCount("show my last 3 transactions"));
        assertEquals(Optional.of(10), Entities.transactionCount("my 10 most recent payments"));
        assertEquals(Optional.of(4), Entities.transactionCount("past 4 purchases please"));
        assertEquals(Optional.of(1), Entities.transactionCount("last 1 payment"));
        assertEquals(Optional.empty(), Entities.transactionCount("show my recent transactions"));
        assertEquals(Optional.empty(), Entities.transactionCount("last 0 payments"));
    }

    @Test
    void removesTheTransactionCountSoItIsNotReadAsAnAmount() {
        assertEquals(Optional.empty(), Entities.amount(Entities.withoutTransactionCount("show my last 3 transactions")));
        assertEquals(Optional.empty(), Entities.amount(Entities.withoutTransactionCount("my 10 most recent payments")));
        assertEquals(money("20.00"), Entities.amount(Entities.withoutTransactionCount("£20, and my last 4 payments")));
    }

    @Test
    void transferConfirmsTheFullGroupedAmount() {
        ChatBot bot = new ChatBot(IntentClassifier.fromResource(), Bank.demo());
        String reply = bot.reply("send £1,000 to Yusuf");
        assertTrue(reply.contains("Send £1,000.00 to Yusuf (flatmate)?"), reply);
    }

    @Test
    void transferUsesTheWholeKAmount() {
        ChatBot bot = new ChatBot(IntentClassifier.fromResource(), Bank.demo());
        String reply = bot.reply("send £1.5k to Yusuf");
        assertTrue(reply.contains("You only have £1,250.00 available"), reply);
        reply = bot.reply("1k");
        assertTrue(reply.contains("Send £1,000.00 to Yusuf (flatmate)?"), reply);
    }

    @Test
    void readsAmountsGivenInPence() {
        assertEquals(money("0.50"), Entities.amount("send 50p to Yusuf"));
        assertEquals(money("0.75"), Entities.amount("pay 75 pence to 12345678"));
        assertEquals(money("0.05"), Entities.amount("5p"));
        assertEquals(money("0.99"), Entities.amount("99 P please"));
        assertEquals(money("1.20"), Entities.amount("120p"));
        assertEquals(money("20.00"), Entities.amount("£20 to my pot"));
        assertEquals(Optional.empty(), Entities.amount("1234p"));
    }

    @Test
    void transferInPenceIsConfirmedInPounds() {
        ChatBot bot = new ChatBot(IntentClassifier.fromResource(), Bank.demo());
        String reply = bot.reply("send 50p to Yusuf");
        assertTrue(reply.contains("Send £0.50 to Yusuf (flatmate)?"), reply);
    }

    @Test
    void readsKAsThousands() {
        assertEquals(money("1500.00"), Entities.amount("send £1.5k to Yusuf"));
        assertEquals(money("2000.00"), Entities.amount("pay 2k to 12345678"));
        assertEquals(money("3000.00"), Entities.amount("3K quid"));
        assertEquals(money("2500.00"), Entities.amount("2.5k pounds"));
        assertEquals(money("1000.00"), Entities.amount("£1k"));
        // A k that starts another word is not shorthand.
        assertEquals(money("5.00"), Entities.amount("£5kg of rice"));
        assertEquals(Optional.of("12345678"), Entities.account("send 1k to 12345678"));
    }

    @Test
    void keepsFractionsOfAPennyInsteadOfRoundingThemAway() {
        assertEquals(money("20.555"), Entities.amount("send £20.555 to Yusuf"));
        assertEquals(money("20.555"), Entities.amount("pay 20.555 to 12345678"));
        assertEquals(money("0.005"), Entities.amount("0.005 pounds"));
        assertEquals(money("1234.567"), Entities.amount("£1.234567k"));
        // Trailing zeros are still whole pennies.
        assertEquals(money("20.50"), Entities.amount("£20.500"));
        assertEquals(money("20.50"), Entities.amount("£20.5"));
        assertEquals(money("1234.50"), Entities.amount("1.2345k quid"));
    }

    @Test
    void transferOfAFractionOfAPennyIsAskedAgain() {
        Bank bank = Bank.demo();
        ChatBot bot = new ChatBot(IntentClassifier.fromResource(), bank);
        String reply = bot.reply("send £20.555 to Yusuf");
        assertTrue(reply.contains("use at most two decimal places. How much would you like to send to Yusuf (flatmate)?"), reply);
        reply = bot.reply("£20.55");
        assertTrue(reply.contains("Send £20.55 to Yusuf (flatmate)?"), reply);
        bot.reply("yes");
        assertEquals(new BigDecimal("1229.45"), bank.balance());
    }

    @Test
    void spotsAccountNumbersWithTheWrongNumberOfDigits() {
        assertEquals(Optional.of("1234567"), Entities.wrongLengthAccount("send £20 to 1234567"));
        assertEquals(Optional.of("123456789"), Entities.wrongLengthAccount("123456789"));
        // Eight digits is a proper account number, and six or fewer is an amount.
        assertEquals(Optional.empty(), Entities.wrongLengthAccount("send £20 to 12345678"));
        assertEquals(Optional.empty(), Entities.wrongLengthAccount("send 250000 to Yusuf"));
        // Numbers written as money aren't account numbers.
        assertEquals(Optional.empty(), Entities.wrongLengthAccount("£1234567"));
        assertEquals(Optional.empty(), Entities.wrongLengthAccount("1234567 pounds"));
        assertEquals(Optional.empty(), Entities.wrongLengthAccount("1234567.50"));
    }

    @Test
    void readsAccountNumbersWrittenInTwoGroups() {
        assertEquals(Optional.of("87654321"), Entities.account("send money to 8765 4321"));
        assertEquals(Optional.of("87654321"), Entities.account("pay 8765-4321"));
        assertEquals(Optional.of("87654321"), Entities.account("send £20 to 8765 4321"));
        // Neither half is an amount.
        assertEquals(Optional.empty(), Entities.amount("send money to 8765 4321"));
        assertEquals(money("20.00"), Entities.amount("send £20 to 8765 4321"));
        assertEquals(money("20.00"), Entities.amount("8765 4321, £20"));
        assertEquals(Optional.empty(), Entities.wrongLengthAccount("send £20 to 8765 4321"));
    }

    @Test
    void numbersThatOnlyLookLikeASplitAccountAreLeftAlone() {
        // Money, longer runs of groups and groups of other sizes aren't account numbers.
        assertEquals(Optional.empty(), Entities.account("£1000 2000"));
        assertEquals(Optional.empty(), Entities.account("1000 2000 pounds"));
        assertEquals(Optional.empty(), Entities.account("1234 5678 9012"));
        assertEquals(Optional.empty(), Entities.account("123 45678"));
        assertEquals(Optional.empty(), Entities.account("1234 5678.50"));
        assertEquals(money("1000.00"), Entities.amount("£1000 2000"));
    }

    @Test
    void transferToASplitAccountNumberAsksToConfirmIt() {
        ChatBot bot = new ChatBot(IntentClassifier.fromResource(), Bank.demo());
        String reply = bot.reply("send £20 to 8765 4321");
        assertTrue(reply.contains("Send £20.00 to Yusuf (flatmate)?"), reply);
        bot = new ChatBot(IntentClassifier.fromResource(), Bank.demo());
        reply = bot.reply("I want to make a transfer");
        reply = bot.reply("1122 3344");
        assertTrue(reply.contains("How much would you like to send to account 11223344?"), reply);
    }
}

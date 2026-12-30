# Banking Chatbot AI

[![Build and test](https://github.com/simohamedd/banking-chatbot-ai/actions/workflows/build.yml/badge.svg)](https://github.com/simohamedd/banking-chatbot-ai/actions/workflows/build.yml)

A banking assistant you chat with in the terminal. It understands what you're asking with a naive Bayes text classifier written from scratch, picks out amounts and account numbers, and holds a short conversation to complete tasks safely.

## What it can do
- Tell you your balance and recent transactions (the last five, or as many as you ask for: "show my last 10 payments", up to 20)
- Make a transfer, asking for the account or amount if you left them out, and checking the amount and recipient as soon as it has them, and confirming before money moves (amounts like `£1,250.50` are read in full, and an amount below a penny like `£20.555` is asked for again rather than rounded, and an account number with a digit missing or one too many is pointed out rather than ignored)
- Add up what you've spent ("how much did I spend this week?"), today, this week, this month or over the last N days, and the last 30 days if you don't say; money that came in is mentioned separately. Like the balance, this can be asked in the middle of a transfer
- List your saved payees and their account numbers ("who are my payees?"), even in the middle of a transfer
- Block a lost or stolen card, and unblock it if it turns up, each after you confirm
- Give branch opening hours, and say hello and goodbye

## How it works
1. **Tokenizer:** lower-cases, removes filler words, replaces numbers with a `<num>` token and trims word endings.
2. **Classifier:** multinomial naive Bayes with Laplace smoothing, trained on about 125 example phrases in `src/main/resources/intents.txt`. Add a line there to teach it something new: the intent, a tab, then the phrase. A line the classifier can't learn from (no tab, often because an editor turned it into spaces; an intent name that isn't lower-case words joined by underscores; a phrase made only of filler words) stops the bot from starting with the file and line number. The bot also refuses to start if the phrases use an intent it has no answer for, so a typo like `balnce` is caught instead of quietly replying "I'm not sure how to help with that yet".
3. **Confidence:** if no intent is likely enough, the bot says it didn't understand instead of guessing.
4. **Entities:** regular expressions find amounts (`£20`, `20 pounds`, `20 quid`, `50p`, `£1.5k`) and 8-digit account numbers (also written in two groups, like `8765 4321` or `8765-4321`, without either half being read as an amount), and saved payees can be named instead ("send £20 to Yusuf").
5. **Dialogue:** the bot remembers a half-finished transfer across turns, filling in whatever is still missing from each reply ("£50 to Yusuf" answers both questions), and only acts on a clear "yes": a yes or no word only counts at the start of the reply ("yes please", "ok, go ahead"), so a reply like "yusuf" or "nathan" just gets asked again. At that point a different amount or payee ("make it £30", "actually send it to Yusuf") updates the transfer and asks again, and is checked like the original, so "yes but make it £30" never sends the old amount. Before sending to an account number that isn't a saved payee, the confirmation also asks the customer to check the number, since money sent to a mistyped account is hard to get back. A quick question in the middle ("what's my balance?", "who are my payees?", "when do you open?") is answered and the bot then repeats what it was waiting for, so the transfer or card request carries on. A new request instead (say "I lost my card" halfway through a transfer) drops the unfinished one, says so, and is handled straight away.

## Run
```bash
mvn -q compile exec:java
```

## Test
```bash
mvn test
```
Includes a leave-one-out test: each training phrase is held back in turn and the classifier must still get it right.

## Licence
MIT. See [LICENSE](LICENSE).

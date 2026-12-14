# Build plan

Round 2 runs from 16 to 20 December. No code exists before 16 December, as the Cup rules require. The plan is to build four flows well rather than everything half-way.

## Day by day

| Day | Date | What gets built | Done when |
|---|---|---|---|
| 1 | 16 Dec | Android app shell. Remember and Do in the selection toolbar. Card sheet UI. | Selecting text in any chat app opens the Knot sheet |
| 2 | 17 Dec | Rules layer (dates, amounts, IDs, OTPs). Gemma model via LiteRT-LM with JSON output. Grounding check. Encrypted vault. | The refund message becomes a correct card, offline |
| 3 | 18 Dec | Do actions: calendar, Wi-Fi connect, UPI pre-fill that stops at the PIN, share a file | Four actions work from cards |
| 4 | 19 Dec | Knots ledger (owed to you, you owe). Promise tracker: follow-up when late, untie when a matching SMS arrives. Ask Knot search. Offline queue. | Missed refund raises a follow-up, a matching credit unties it, and an airplane-mode question gets answered |
| 5 | 20 Dec | Scam check, privacy screens, activity log, battery and latency numbers, demo video | Team video recorded on a real phone |

## The four demo flows

1. **Refund promise.** Select the refund message, tap Remember, see the card with the due date worked out. Move the clock past the due date; the follow-up appears.
2. **Hall ticket.** A friend asks for a hall ticket by tomorrow evening. Tap Do: Knot finds the PDF, shares it, and sets a reminder for the form deadline.
3. **Offline.** Turn on airplane mode. Ask "Rahul's Wi-Fi password". Queue "send Amma my PNR". Turn airplane mode off; it sends.
4. **Scam.** Select a "KYC expired, click here" SMS. Knot warns instead of acting.

## Risks

| Risk | Plan |
|---|---|
| The model is too slow on mid-range phones | Rules layer handles the common cases instantly; the model only fills what rules can't |
| Some apps don't use the standard selection menu | Circle to Knot (screenshot + OCR) covers them |
| Model misreads Tamil or Tanglish | Test set of real messages from our own phones (with consent); fall back to "save as note" when unsure |
| Screen automation breaks between app versions | Use intents and deep links for all four demo flows; no automation needed for the demo |

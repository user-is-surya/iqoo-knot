# Architecture

Everything below runs on the phone. There is no Knot server.

```
 ┌──────────────── Entry points ────────────────┐
 │ Selection menu: Remember / Do  (PROCESS_TEXT)│
 │ Circle part of the screen (OCR)              │
 │ Long-press a notification                    │
 │ Share a screenshot / "remember this" voice   │
 └──────────────────────┬───────────────────────┘
                        ▼
        Context: app name, sender, message time
                        ▼
 ┌──────────── Understand (on-device) ──────────┐
 │ 1. Fast rules: OTP, card, Aadhaar, UPI ref,  │
 │    PNR, amounts, dates (regex + checksums)   │
 │ 2. Small LLM → JSON card                     │
 │    {type, title, ids[], amount, due, party}  │
 │ 3. Grounding check: every id / amount / date │
 │    must exist in the source text             │
 │ 4. Scam check before any "Do" is offered     │
 └──────────────────────┬───────────────────────┘
                        ▼
   ┌──────────┐   ┌──────────────┐   ┌─────────────────┐
   │ Vault    │   │ Action       │   │ Promise tracker │
   │ SQLCipher│   │ planner      │   │ due dates +     │
   │ + vectors│   │ (templates)  │   │ SMS/notif check │
   └────┬─────┘   └──────┬───────┘   └────────┬────────┘
        ▼                ▼                    ▼
   Ask Knot        Intents / deep links   Follow-up card when late,
   (offline)       → user approves        untie when kept
                         ▼
               Offline queue (WorkManager,
               runs when network is back)
```

## Components

| Part | Prototype (Android app) | As a built-in iQOO feature |
|---|---|---|
| Selection entry | `ACTION_PROCESS_TEXT` activities labelled "Remember" and "Do" | Native items in the system selection toolbar |
| Screen context | Accessibility service reads app name and nearby text, only after a selection | System passes context directly, no accessibility service needed |
| Circle to Knot | Screenshot + on-device OCR (ML Kit text recognition) | Same, from the system gesture |
| Model | Gemma 4 E2B or Gemma 3n E2B via Google AI Edge LiteRT-LM, int4 | Same model on the NPU, shared with other OriginOS AI features |
| Search | On-device text embeddings + SQLite vector index | Same |
| Storage | SQLCipher, key in Android Keystore, vault behind biometric prompt | Same |
| Actions | Calendar insert intent, Wi-Fi suggestion API, `upi://pay` deep link, share sheet, app deep links | Same, plus partner "Knot-ready" links |
| Promise check | NotificationListenerService + SMS read (user grants) | Same |
| Offline queue | WorkManager with `NetworkType.CONNECTED` | Same |

## The understanding step

The model is asked to fill a fixed schema, not to write free text:

```json
{
  "type": "refund_promise",
  "title": "₹1,249 refund from QuickBite",
  "ids": ["QB-58213"],
  "amount": 1249,
  "due": "2026-12-22",
  "due_reason": "5-7 working days from 2026-12-11",
  "party": "QuickBite Support",
  "source_span": "Your refund of ₹1,249 for order #QB-58213 will be credited ... in 5-7 working days."
}
```

Every card is either **owed to you** (someone promised you something) or **you owe** (you promised something), which is how the Knots ledger is split. Card types for the prototype: `refund_promise`, `delivery_promise`, `you_promised`, `bill_due`, `event`, `reference_id`, `wifi`, `address`, `contact`, `task`, `note`. Anything else falls back to `note`.

Two rules keep it honest:

1. **Grounding.** IDs, amounts and dates in the JSON must match text in `source_span`. If they don't, that field is dropped and the card asks the user to fill it in.
2. **Dates come from the message, not from today.** "Tomorrow" in a message sent on 3 Dec means 4 Dec. When a range is given ("5-7 working days"), Knot uses the later end and shows how it got there.

## Battery and heat

The model only loads when someone taps Remember or Do, or asks Knot a question. Nothing runs in the background except the promise tracker, which is a cheap text match on incoming SMS and notifications against open cards. We'll report load time, time to card, peak memory and battery per 100 selections from the prototype.

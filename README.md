# Knot

A feature we're proposing for iQOO phones (OriginOS), from team **The Codefathers** (Surya B, Hashritha R H). iQOO Builders Cup 2026, Productivity track.

![Knot: your phone hears promises all day. Knot keeps them.](assets/cover.png)

The deck, 15 slides: [deck/Knot-deck.pdf](deck/Knot-deck.pdf)

## The insight

Your phone shows you hundreds of things a day that you'll need again: a PNR, a refund date, a friend's address, a deadline in the class group, a bill amount, a Wi-Fi password. It forgets every one of them. The only tool in the text selection menu is Copy, and it holds one thing until you copy the next. So people screenshot everything, forward messages to themselves, and still can't find that one detail when it matters.

Some of those messages are details. Some are promises, made to you ("refund in 5-7 working days", "pickup on Thursday") or by you ("I'll send the report by Monday 9 AM"). Promises are where forgetting costs money. Between April 2025 and July 2026, India's National Consumer Helpline handled 1,66,189 refund complaints, and 1,00,466 of them were about online shopping ([DD India](https://ddindia.co.in/2026/09/national-consumer-helpline-facilitates-over-rs-105-crore-in-refunds-to-consumers/), Sept 2026). That only counts the people who chased it as far as a government helpline.

## Who it's for

We designed around three illustrative people:

- **Divya, 19**, an engineering student. Deadlines arrive in five WhatsApp groups and two college portals.
- **Meena, 44**, who orders for the whole family. She usually has two refunds and a replacement in progress across three shopping apps.
- **Ramesh, 67**, retired, reads Tamil first. Every week he asks his son to find "that SMS about the gas booking".

The same gap shows up for working people turning chat messages into tasks, and for travellers who need their booking details where there's no network.

## What Knot does

Knot adds two options to the text selection menu of every app, next to Copy: **Remember** and **Do**. Select any text, circle part of the screen or long-press a notification, and Knot works out what it is and what you'll probably want to do with it. It handles almost anything you can select. Tracking promises is the part nothing else does, so the screens below follow one refund from start to finish.

The words the product uses come from its name: saving something *ties a knot*, and when the promise is kept, the knot *unties*.

| Select | Tie a knot | The ledger |
|---|---|---|
| ![Remember and Do in the selection menu](assets/01-select.png) | ![Tie a knot sheet for a refund](assets/02-tie.png) | ![Knots ledger: owed to you and you owe](assets/03-ledger.png) |
| Remember and Do sit in the menu everyone already uses. Nothing new to learn. | Knot reads the order ID, amount and date on the phone. "5-7 working days" sent on 11 Dec becomes 22 Dec. | Every open promise in one place, split into **owed to you** and **you owe**. |

| Late | Kept | Offline |
|---|---|---|
| ![Follow-up when a refund is late](assets/04-late.png) | ![Knot unties when the refund arrives](assets/05-untied.png) | ![Ask Knot in airplane mode](assets/06-offline.png) |
| No matching credit in your bank SMS by the due date? Knot prepares the complaint. You see it before it's sent. | When the credit SMS comes in, the knot unties by itself. | Ask in English, Tamil, Hindi or a mix, with no network. Anything that needs internet waits in a queue. |

A few of the things it handles:

| You select | Remember | Do |
|---|---|---|
| A refund, pickup or callback promise | Ties a knot with a due date | Prepares a follow-up if it's late |
| Something you promised ("by tonight") | Adds it under "You owe" | Reminds you, finds the file to send |
| A bill or amount due | Saves the due date | Opens your UPI app with the amount filled in. You enter the PIN. |
| PNR, order ID, UPI reference | Saves it to the vault | Checks status, shares it with family |
| A date or meeting | Saves the event | Adds it to the calendar |
| Wi-Fi name and password | Saves both | Connects |
| An address | Saves the place | Opens navigation |
| A recipe | Saves it | Turns the ingredients into a shopping list |
| A GST number or account detail from a client | Saves it with who sent it | Fills it in when you need it |
| An OTP | Never stored | Nothing |
| A scam-looking message | Not saved | Shows a warning instead |

## Where it fits

![Positioning: Knot remembers, acts, and comes back to you](assets/positioning.png)

| Product | Remembers | Acts | Comes back to you |
|---|---|---|---|
| Little V Memory 2.0, OriginOS 6 ([Business Standard](https://www.business-standard.com/technology/tech-news/vivo-android-16-originos-6-features-india-launch-on-october-15-125101300197_1.html)) | Yes | No | No |
| Nothing Essential Space | Yes | No | No |
| Moto AI "Remember this" ([Android Authority](https://www.androidauthority.com/motorola-recall-feature-android-3454427)) | Yes | No | No |
| Pixel Magic Cue ([Google](https://blog.google/products/pixel/google-pixel-magic-cue-ai-feature/)) | From Google apps | Suggests | While you're in an app |
| Phone agent apps such as PokeClaw ([GitHub](https://github.com/agents-io/PokeClaw)) | No | Yes, when you describe the task | No |
| **Knot** | Yes | Yes | Yes, when a promise is due |

We think Knot could grow out of vivo's own Little V Memory rather than sit beside it as a separate feature.

## How it works

```
Select ─► Understand ─────────────► Check ──────────────► Keep and act
          rules + small Gemma       every number must      encrypted vault
          model on the NPU          appear in the source   intents, UPI link that stops at PIN
          (LiteRT-LM)               text; scam patterns    promise tracker (SMS, notifications)
                                    blocked                offline queue (WorkManager)
```

- Remember and Do get into other apps' selection menus through `ACTION_PROCESS_TEXT`, which Android has supported since 6.0 ([Android Developers](https://medium.com/androiddevelopers/custom-text-selection-actions-with-action-process-text-191f792d2999)). As a built-in feature, OriginOS would add them natively.
- A small Gemma model (Gemma 4 E2B or Gemma 3n E2B) runs on the phone through Google AI Edge LiteRT-LM ([Google](https://blog.google/innovation-and-ai/technology/developers-tools/winning-entries-gemma-4-good-challenge/)) and fills a fixed JSON schema. Fast rules handle OTPs, amounts, dates and reference IDs first.
- Dates are worked out from the message's own timestamp, not from today, and the card shows the working.
- The model loads only when you tap Remember or Do. Our prototype target is a card in under two seconds. The only thing that runs in the background is a text match on incoming SMS and notifications against open knots.

Details: [docs/architecture.md](docs/architecture.md)

## Rules Knot doesn't break

- **It reads only what you select.** Background capture is off unless you turn it on for a specific app. Banking apps and password fields are never read.
- **Nothing leaves the phone.** No Knot account, no Knot server. The vault is encrypted and opens with your fingerprint.
- **It never touches a PIN, OTP or password.** Payments stop at the UPI PIN screen. OTPs are never saved.
- **A message can't give it orders.** Selected text is treated as data. Actions come from fixed templates and can't add a new payee.

It's designed for India's Digital Personal Data Protection Act, 2023. The full threat list is in [docs/privacy-and-safety.md](docs/privacy-and-safety.md).

## How we'd measure it

The measure we'd use is **knots untied per weekly user**. Every untied knot is a refund that arrived, a deadline met or a bill paid.

Guardrails: cards with a wrong number or date, follow-ups people dismiss, and battery used per 100 selections. If any of these get worse, they should be fixed before new features are added.

## A possible rollout

1. A beta feature in OriginOS on the iQOO 16 in India. English, Tamil and Hindi. Refunds, bills, PNRs and deadlines.
2. "Knot-ready" status links with delivery, travel and banking apps, so a follow-up resolves in one tap.
3. The rest of the iQOO and vivo lineup, and more Indian languages.

## Prototype plan (16 to 20 December)

Nothing is built before 16 December, as the Cup rules require. We'll build four flows well: refund, deadline, offline and scam. Day-by-day plan: [docs/build-plan.md](docs/build-plan.md)

## Team

**The Codefathers**, B.Tech AI & Data Science, Chennai Institute of Technology: Surya B and Hashritha R H.

## Sources

- National Consumer Helpline refund data: [DD India](https://ddindia.co.in/2026/09/national-consumer-helpline-facilitates-over-rs-105-crore-in-refunds-to-consumers/)
- Little V Memory 2.0: [Business Standard](https://www.business-standard.com/technology/tech-news/vivo-android-16-originos-6-features-india-launch-on-october-15-125101300197_1.html)
- Pixel Magic Cue: [Google](https://blog.google/products/pixel/google-pixel-magic-cue-ai-feature/)
- Moto AI "Remember this": [Android Authority](https://www.androidauthority.com/motorola-recall-feature-android-3454427)
- `ACTION_PROCESS_TEXT`: [Android Developers](https://medium.com/androiddevelopers/custom-text-selection-actions-with-action-process-text-191f792d2999)
- Gemma with LiteRT-LM on Android: [Google](https://blog.google/innovation-and-ai/technology/developers-tools/winning-entries-gemma-4-good-challenge/)

The screens here are design mockups. QuickBite, ShopKart and every person named in them are made up.

# Cauvery Store messages: setup guide

All customer messages are shown at **https://cauverystore.in/messages-desk** (Admin and Super Admin only).
A channel stays off until its keys are added in Railway (backend service, Variables). Type the keys into
Railway yourself and never share them in a chat.

| Channel | What is needed |
|---|---|
| Email | Nothing. The existing support inbox is shown in the Email tab. |
| Website chat | Nothing. Shoppers press "Talk to a person". |
| Telegram | 2 variables |
| WhatsApp | 4 variables and a Meta developer app |
| Facebook | 4 variables and the same Meta app |
| Instagram | The Facebook variables plus 1 |

## 1. Telegram

1. In Telegram, open **@BotFather**, send `/newbot` and follow its questions.
2. In Railway add `TELEGRAM_BOT_TOKEN` with the token BotFather gives you.
3. Add `TELEGRAM_WEBHOOK_SECRET`: make up 40 or more letters and numbers, no spaces or symbols.
4. After Railway restarts, open the dashboard, **Channels**, **Connect Telegram** (Super Admin).
5. Write to the bot from your phone. The chat appears within about 15 seconds.

## 2. Meta app (needed for WhatsApp, Facebook and Instagram)

1. At developers.facebook.com create a Business app in the store's Meta business account.
2. Add to Railway: `META_APP_SECRET` (App settings, Basic) and `META_VERIFY_TOKEN` (made up, 40+ letters and numbers).
3. For each product, set the webhook:
   - Callback URL: `https://cauvery-store-backend-production.up.railway.app/api/messages/meta`
   - Verify token: the same `META_VERIFY_TOKEN`
   - Field: `messages`

**WhatsApp:** add `WHATSAPP_TOKEN` (a permanent system-user token with the WhatsApp messaging permission)
and `WHATSAPP_PHONE_NUMBER_ID` (the id, not the phone number). Check Meta's current prices first. A number
used in the ordinary WhatsApp app may have to be moved before it can be used here.

**Facebook:** add `FACEBOOK_PAGE_ID` and `FACEBOOK_PAGE_TOKEN` (long-lived page token), and subscribe the page to the app.

**Instagram:** the account must be professional and linked to the Facebook page, with message access allowed
in its settings. Add `INSTAGRAM_ACCOUNT_ID`. This uses the Facebook page token.

Until Meta approves the app (App Review), Facebook and Instagram messages work only for people with a role on the app.

## 3. Automatic replies

Off by default: each reply is saved as a **Preview** and nothing is sent. After checking the previews, set
`MESSAGES_AUTOREPLY_LIVE=true`. Set it back to `false` to stop.

- Answers close FAQ matches with the FAQ's own text.
- For order questions it asks the customer to sign in. It never sends order details on these channels.
- Refunds, complaints, payments, photos, long messages, requests for a person and unclear messages wait for you.
- At most 5 automatic replies per customer per day, and none for 24 hours after a person replies.
- The website's "Talk to a person" is never answered automatically.

## 4. Good to know

- Alert emails go to `MESSAGES_NOTIFY_EMAIL` (default support@cauverystore.in), at most one an hour per chat.
- WhatsApp, Facebook and Instagram allow a normal reply only within 24 hours of the customer's last message.
- A failed reply is shown in red and is not sent again automatically.
- WhatsApp photos, videos, voice notes, stickers and files open on the desk. For Instagram and Facebook, open them in that app.
- WhatsApp locations (with a map link), contacts, button and list choices, forms, products, order requests, reactions, edits and deletions are written out as text. An order request is not a paid order.
- WhatsApp never passes some messages to a business number, such as polls and group invitations. The desk says so, with a ready reply asking the customer to send it again as text or a photo.
- A chat shows the name WhatsApp gives. If there is none, it shows "Customer" and the last 4 digits until a later message brings a name. Press Edit name to type your own: customers never see it, and it is not replaced. Save an empty box to remove it.
- Chats are kept until you delete them. A signed-in shopper's website chats are deleted with their account.
- The store's privacy policy should mention these channels before they are switched on.
- OpenClaw is not used by this.

## WhatsApp follow-up after 24 hours

WhatsApp only allows normal replies within 24 hours of the customer's last message. After that, the desk shows a **Send follow-up** button (for up to 7 days, once per customer message). It sends a Meta-approved template that asks the customer to reply. When they reply, normal replies work again. Meta charges a small fee per template.

1. In WhatsApp Manager → Message templates, create a template (category Utility, language English) with no variables, for example: "Hello, this is Cauvery Store. We have a reply to your message. Please reply here so we can continue." Wait for it to show **Active**.
2. In Railway, on cauvery-store-backend, set `WHATSAPP_FOLLOWUP_TEMPLATE` to the template's name (for example `chat_follow_up`). If the language is not plain English (`en`), also set `WHATSAPP_FOLLOWUP_LANGUAGE` (for example `en_US`).

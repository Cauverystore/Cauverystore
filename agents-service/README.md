# Cauvery Store agents

A small app that runs **separately from the store**, with **its own AI brain**. An open model
runs inside the app's own container, so no outside AI company or API key is involved, and
nothing is sent anywhere except the store. Its agents only **prepare drafts**. A person approves
everything in Cauvery Admin.

## The brain

- **Model:** Qwen3 4B Instruct, an open model under the Apache 2.0 licence, so commercial use is
  allowed. It runs through Ollama (pinned at version 0.40.13), and is baked into the image by
  `Dockerfile.ownbrain`.
- **How a run works:** each scheduled run starts the model, the agents do their work, and the
  container stops. The server is only busy, and only paid for, while it is working.
- **Quiet days:** each run first asks the store whether anything is queued. If nothing is, the
  model is never started and the run ends in seconds.
- **Speed:** it runs on an ordinary server processor (CPU). Expect roughly one to a few minutes
  per product. A run stops starting new products after 45 minutes (`AGENT_MAX_MINUTES`).
- **Memory:** about 4–5 GB while running.
- **Rented AI instead (optional):** you can switch to a rented AI service later.
  `Dockerfile.hosted` together with `AI_BASE_URL`, `AI_API_KEY` and `AI_MODEL` works with any
  OpenAI-compatible provider.

## Listing Agent

1. In Admin, go to **Agent Drafts**. Paste product-page links from any supplier's website (one
   product per link, not a home or category page) and click **Queue for the agent**. Ad-tracking
   tags such as `gclid` and `utm_*` are removed automatically.
2. The agent runs on a schedule: 6:00, 12:00 and 18:00 India time, set in `railway.json`. Each
   run, it:
   - takes queued links one at a time,
   - reads each product's live data from the supplier and skips anything out of stock
     (Shopify shops through their product data address; any other site through the page's
     schema.org Product data, or its Open Graph tags if there is none),
   - writes a fresh listing and suggests a category and HSN code,
   - sends the draft back to the store.
3. The store checks each draft. The HSN code must be a real code and the category must exist.
   The store also sets the price with its own rule: cost × 2, rounded up to end in 9.
4. In **Agent Drafts → Ready to review**, click **Open in Add Product**. Check the form, add the
   MRP and photos, and press **Create**.

The agent can only use `/api/agent/**` on the store, protected by `AGENTS_TOKEN`. That lets it
take queued links, read the category list and send back drafts. It cannot create, change or
publish products.

## Settings (Railway variables)

| Variable | Needed | What |
|---|---|---|
| `STORE_API_URL` | yes | the store backend address |
| `AGENTS_TOKEN` | yes | the same secret as `AGENTS_TOKEN` on the store backend |
| `AGENT_BATCH_SIZE` | no | most products per run (default 10) |
| `AGENT_MAX_MINUTES` | no | stop starting new products after this long (default 45) |
| `AI_TIMEOUT` | no | seconds to wait for one answer (default 900 with the own brain) |

## Commands

```
python -m unittest discover -s tests -t .   # tests (no model needed)
python -m agents check    # are the store and the AI reachable?
python -m agents run      # one run now
```

## Deploying on Railway

Add a new service from this GitHub repo with **Root Directory** `agents-service`. Railway reads
`railway.json`, which builds the own-brain image and sets the schedule. Then set the variables
above. Give the service at least 8 GB of memory. On the store's backend service, set
`AGENTS_TOKEN` to the same secret.

## Stock and Price Watcher

Runs on every schedule and uses no AI (`python -m agents watch`). It reads the supplier's stock and cost for products created from agent drafts, and the store applies these rules:

- Out of stock: hide. Back in stock: show again.
- Cost change up to 15%: reprice at cost x2 ending in 9, never above MRP.
- Bigger change, price above MRP, or a product with an offer, discount or variants: hide and alert an admin. Switching it back on accepts the new cost.
- If most products look out of stock at once, nothing is changed.

It only records what it would do until `AGENTS_WATCH_LIVE=true` is set on the **store backend** service. See Admin → Audit Logs for `WATCH_PREVIEW_*` entries.

## Auto-publish

After each watcher and listing run, the store re-checks waiting drafts. A draft goes on sale only when Admin → Supplier Labels has its confirmed label and written photo permission, and the compliance score is 100. Otherwise it stays in Agent Drafts with what is still needed.

It only reports until `AGENTS_PUBLISH_LIVE=true` and `AGENTS_PUBLISH_SELLER_ID` are set on the **store backend** service.

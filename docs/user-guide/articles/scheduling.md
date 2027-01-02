# How scheduling works

Histmersion's agents do their work in small pieces: enrich one source, review one article,
sweep one goal for new papers. Each piece is an **item** that belongs to a
[process manager](autopilot.md). The **scheduler** decides which item starts next.
This page explains how it decides, what can hold an item back, and the settings that
change its decisions.

You do not need to set anything for the scheduler to work. Read this page when you want
to know why something has not started yet.

## Where to look

- In the web page, open **Research › Overview** and unfold **Agent managers, in detail**.
  The **Who acts next** panel shows the last decision. Under it, **What runs next** shows,
  for each goal, when its next scheduled sweep fires and what holds its work back.
- On the command line:

```bash
histmersion agent schedule                 # what runs next, per goal
histmersion agent scheduler                # the last decision: what started, what waits and why
histmersion agent scheduler why 41         # why item #41 is where it is
histmersion agent stalls                   # goals that made no progress for days, and what unblocks each
```

Your AI assistant has the same answers through the MCP tools `schedule`, `scheduler`,
`scheduler_why` and `stalls`.

## What one pass does

The managers look at their items every 30 seconds (`agents.managers.tick-seconds`).
Each time, the scheduler makes **one pass**:

1. It collects every item that is ready to run. An item is ready when its manager is
   active, it is not held, and its "not before" time has passed. (A failed item waits
   longer after each failure before it is ready again.)
2. It puts them in order (see [The order](#the-order)).
3. It goes down the list and starts each item that fits within the
   [limits](#the-limits). An item that does not fit **waits**, with the first limit that
   stopped it.

Every answer says how old the last pass is, for example "last pass 12 s ago (live)".
Right after the server starts, no pass has run yet. The answer then says
"no pass since the restart: dry pass, nothing was started". A dry pass shows what the
scheduler *would* do now. It starts nothing and counts nothing.

## Scheduled sweeps (crons)

Some managers work on a timetable, not only on items. A goal's **watcher** looks for new
papers, and a **seeding manager** proposes new articles. Each has a **cron**: a rule such
as "every Monday at 06:00". The times are always in UTC.

- `@daily`, `@weekly` and `@monthly` mean once a day, a week or a month.
- Five fields, such as `0 6 * * 1`, mean minute, hour, day of the month, month and
  weekday (here: 06:00 every Monday).

When a cron fires, the manager adds items. Those items then go through the scheduler like
any other. **What runs next** lists each cron's next firing. "due now" means the time has
passed and the next managers' tick fires it. A paused or stopped manager's cron does not
fire.

Settings:

| setting | what it does |
|---|---|
| `agents.scheduler.enabled` | `false` stops every cron. Items already queued still run. |
| `agents.scheduler.min-interval-minutes` | A cron may not fire more often than this (60). |
| `agents.autopilot.watch-cron`, `seed-cron`, `finished-watch-cron` | The crons the autopilot gives new managers. It spreads them over the week so that goals do not all fire at once. |

## The order

The scheduler uses one of two **strategies**:

- **type-balanced** (the default). Each kind of work gets its share of the starts, set by
  `agents.scheduler.type-weights`. Within one kind, the highest-priority goal goes first,
  then the oldest item. Every goal keeps moving.
- **goal-first**. The highest-priority goal takes everything it can use first. Newer goals
  wait until older ones have nothing left to run.

Switch it with `histmersion agent scheduler strategy --strategy goal-first`, and go back to
the configured one with `--strategy default`. The choice is kept with who made it and
when.

Three rules stop an item from waiting forever:

- **Aging.** An item gains one priority level for every `agents.scheduler.aging-hours` (24)
  it waits.
- **Maximum wait.** An item that has waited `agents.scheduler.max-wait-hours` (72) goes
  next.
- **Minimum share.** Every kind of work with items gets at least one start among the
  last few (`agents.scheduler.min-share`, 5 % of `share-window`).

A goal's priority and pins come from the **focus**. See them with
`histmersion agent focus`.

## The limits

An item waits, and the scheduler names why, when one of these limits holds:

| the reason shown | what it means | the setting, or what to do |
|---|---|---|
| no place is free | As many runs as allowed are already running. Only runs that run or are queued take a place; a run waiting for your decision does not. | `agents.max-concurrent-runs` (4) |
| its manager runs its most at once | That manager already runs its maximum. | `agents.managers.<kind>.max-runs` |
| plan pool has no call free | A subscription plan (such as a Claude or ChatGPT plan) is busy. | `agents.scheduler.pool-overcommit`, and the plan's floors in `histmersion agent quota` |
| another item writes the same target | Two items would change the same source or article. The second waits for the first. | Wait. |
| the day's or the month's budget is spent | The spending limit is reached. | `agents.budgets.daily-usd`, `monthly-usd`, and a manager's own `daily-usd` |
| no usable model serves its role | No AI model is available for this kind of work right now. | `histmersion agent doctor`, and switch on an [AI provider](../how-to/ai-providers.md) |
| it waits for its plan or filter | A person must approve the goal's plan or an article's filter first. | `histmersion agent approvals` |
| too many planned goals are unfinished | More planned goals are unfinished than allowed, so new plans wait. | `agents.autopilot.max-unfinished-goals` (10) |
| its goal's articles are still in progress | A goal gets new articles only once its current ones are done. | Let the articles finish their review. |
| the autopilot drains | The autopilot is finishing: nothing new starts. | `histmersion agent autopilot mode --mode working` |

Some places are kept for goals that are still collecting sources
(`agents.scheduler.gathering-slots`, 1), so a new goal does not wait behind long reviews.

## When nothing moves

If a goal has made no progress for a few days, `histmersion agent stalls` names the one
reason and what unblocks it. The number of days is `agents.autopilot.stall-days` (3).
Common cases:

- **It waits for you.** Decide its open approvals.
- **Its managers are paused.** Resume them, or set the autopilot back to working.
- **No AI provider is on.** Switch one on in **Research › Models**, or see
  [AI providers](../how-to/ai-providers.md).
- **Nothing is queued.** The goal has no work until its next cron fires. **What runs
  next** shows when that is.

All settings are listed in the [configuration reference](../reference/configuration.md).

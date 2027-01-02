# Reading the workflow floor

The workflow floor shows the research agents' work as a small town on a grid, so you can see at a glance what is
moving, what is stuck, and why. Open it from **Research › Overview** with **Show the floor**. It opens as a window
you can move, resize and keep beside your work.

## What you see

Each kind of work is a little building on its own square. The building says what the work is:

| building | the work |
|---|---|
| radar station | looks for legal copies of a goal's papers |
| open shed | fetched copies waiting to be read in; a buffer, so a full shed is normal |
| library | enriches a new source with its dates, places and findings |
| drafting table | draws up a goal's plan |
| notice board | proposes articles, one pinned card per proposal |
| writing desk | compiles an article page by page |
| review desk with a magnifying glass | a panel of reviewers checks an article |
| booth with a stamp and a gate | a decision: a person when it waits for you, a robot when the autopilot decides |
| in-tray | a list that waits for you (the acquire list, the backlog) |
| clock tower | the scheduler, which decides what starts next |
| workshop | other work the agents or the server do |

A **spark on a mast** marks every station that uses an AI model. **Lit windows and a moving part** (the dish turns,
the page rises, the stamp comes down) mean the station is working right now; dark windows mean nothing runs there.

The cards stacked over a building are its **queue**: the next item nearest the roof, the later ones fainter, and a
**+N** when more wait than are shown.

## The pipes

The lines between buildings are arrow tape painted on the floor, along the grid:

- **green and black, moving**: work flows along the pipe;
- **amber and black, still, with a clock tag**: the work waits by design, for a free place, a retry after a failure,
  or the autopilot's next decision;
- **red and black, still, with a white stop bar and a ! tag**: the work is stuck, and the tag says why (a spent
  budget, no AI model free for the job, a decision that waits for you, the drain);
- **grey, without arrows**: nothing comes down the pipe.

A red or amber flag on a roof repeats the same warning on the building itself. Colour is never the only sign: the
arrows, the stop bar, the tags and the flags say the same thing.

## Finding out more

Point at a building or a pipe, or reach it with **Tab**, to see a card with its queue, how long each item has
waited, why it waits, and who handles it: **you**, **the autopilot** or **the scheduler**. The card's button opens the
runs, managers, approvals or list behind it; a double click on a building does the same.

With the keyboard, **→** follows a pipe downstream, **←** upstream, **↑** and **↓** step through the buildings of the
same column, and **Esc** closes the card. Drag the floor to move it and use the mouse wheel to zoom.

**Show as table** lists every pipe (from, to, status, reason, who handles it, how many wait) and every building with
its queue: the same facts as the drawing, for reading or for a screen reader. The same table is what
`histmersion agent floor` prints and what the AI assistant gets from the `floor` tool.

If your system asks for reduced motion, the floor stands still: the tapes keep their arrows and every building its
lit windows, flags and poses, but nothing moves.

package com.histmersion
package api.personal

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.{path, query, Codec, CodecFormat}

sealed trait PersonalOperations[I, O]

object PersonalOperations extends Catalogue[PersonalOperations], Rendered[PersonalOperations]:
  def markdown[I, O](declared: PersonalOperations[I, O], asked: I, answer: O): Markdown =
    PersonalMarkdown.of(declared, answer)

  case object Bookmarks
      extends PersonalOperations[(Option[Target.Kind], Option[Bookmark.Words], Option[Bookmark.Limit]), Vector[
        Bookmark
      ]]
      with Requires[Permission.PersonalRead]
  case object AddBookmark extends PersonalOperations[Bookmark.New, Bookmark] with Requires[Permission.PersonalWrite]
  case object EditBookmark
      extends PersonalOperations[(Bookmark.Id, Bookmark.Edit), Bookmark]
      with Requires[Permission.PersonalWrite]
  case object RemoveBookmark extends PersonalOperations[Bookmark.Id, Bookmark] with Requires[Permission.PersonalWrite]
  case object Notes
      extends PersonalOperations[
        (Option[Target.Kind], Option[Target.Key], Option[Note.Words], Option[Note.Limit]),
        Vector[Note]
      ]
      with Requires[Permission.PersonalRead]
  case object ShowNote extends PersonalOperations[Note.Id, Note] with Requires[Permission.PersonalRead]
  case object AddNote extends PersonalOperations[Note.New, Note] with Requires[Permission.PersonalWrite]
  case object EditNote extends PersonalOperations[(Note.Id, Note.Edit), Note] with Requires[Permission.PersonalWrite]
  case object RemoveNote extends PersonalOperations[Note.Id, Note] with Requires[Permission.PersonalWrite]
  case object Reading
      extends PersonalOperations[(Option[Target.Kind], Option[ReadMark.Show], Option[ReadMark.Limit]), Vector[ReadMark]]
      with Requires[Permission.PersonalRead]
  case object MarkRead extends PersonalOperations[ReadMark.Set, ReadMark] with Requires[Permission.PersonalWrite]
  case object MarkOpened extends PersonalOperations[ReadOpened, ReadMark] with Requires[Permission.PersonalWrite]
  case object Unread
      extends PersonalOperations[(Option[Target.Kind], Option[ReadMark.Limit], Option[UnreadPage.Offset]), UnreadPage]
      with Requires[Permission.PersonalRead]
  case object MarkSeen
      extends PersonalOperations[(Seen.Board, Seen.Mark), Seen.Counters]
      with Requires[Permission.PersonalWrite]
  case object Counters extends PersonalOperations[Unit, Seen.Counters] with Requires[Permission.PersonalRead]

  override def words[I, O](declared: PersonalOperations[I, O]): Vector[Command.Word] = declared match
    case Bookmarks                                => Vector(Command.Word("bookmarks"), Command.Word("list"))
    case AddBookmark                              => Vector(Command.Word("bookmarks"), Command.Word("add"))
    case EditBookmark                             => Vector(Command.Word("bookmarks"), Command.Word("edit"))
    case RemoveBookmark                           => Vector(Command.Word("bookmarks"), Command.Word("rm"))
    case Notes                                    => Vector(Command.Word("notes"), Command.Word("list"))
    case ShowNote                                 => Vector(Command.Word("notes"), Command.Word("show"))
    case AddNote                                  => Vector(Command.Word("notes"), Command.Word("add"))
    case EditNote                                 => Vector(Command.Word("notes"), Command.Word("edit"))
    case RemoveNote                               => Vector(Command.Word("notes"), Command.Word("rm"))
    case Reading | MarkRead | MarkOpened | Unread => Command.Word.of(operation(declared).id)
    case MarkSeen | Counters                      => Command.Word.of(operation(declared).id)

  override def guidance[I, O](declared: PersonalOperations[I, O]): Option[Operation.Guidance] = declared match
    case Bookmarks =>
      Some(
        Operation.Guidance(
          "READ ONLY: the person's own bookmarks, newest first — the sources, articles, events, places, pictures " +
            "and goals they marked, places on the map, saved views of Explore (filters, map position, span) and " +
            "periods. `kind` narrows to one (source | article | event | place | picture | goal | view | point | " +
            "period); `q` = words the bookmark's name or the item's title holds; `limit` (default 200). Use to " +
            "learn what the person cares about. You cannot add, change or remove a bookmark: only the person does, " +
            "in the web UI or the CLI."
        )
      )
    case Notes =>
      Some(
        Operation.Guidance(
          "READ ONLY: the person's own notes (Markdown), last changed first, each with what it was left on — a " +
            "source, article, event, place, picture, goal, or a point on the map. `kind` and `id` (a citekey, slug " +
            "or id) = the notes left on one item; `q` = words in the note or the item's title; `limit` (default " +
            "200); one note in full is the tool `note`. Read them as the person's own thoughts, not as sources: " +
            "never cite a note as evidence. You cannot add, change or remove a note: only the person does, in the " +
            "web UI or the CLI."
        )
      )
    case ShowNote =>
      Some(
        Operation.Guidance(
          "READ ONLY: one of the person's own notes in full, by its `id`, with what it was left on. Read it as " +
            "the person's own thought, not as a source: never cite a note as evidence."
        )
      )
    case AddBookmark | EditBookmark | RemoveBookmark | AddNote | EditNote | RemoveNote => None
    case Reading | MarkRead | MarkOpened | Unread                                      => None
    case MarkSeen | Counters                                                           => None

  def operations: Vector[Catalogue.Declared[PersonalOperations, ?, ?]] =
    val bookmarks: Catalogue.Declared[PersonalOperations, ?, ?] = declare(Bookmarks)
    val addBookmark: Catalogue.Declared[PersonalOperations, ?, ?] = declare(AddBookmark)
    val editBookmark: Catalogue.Declared[PersonalOperations, ?, ?] = declare(EditBookmark)
    val removeBookmark: Catalogue.Declared[PersonalOperations, ?, ?] = declare(RemoveBookmark)
    val notes: Catalogue.Declared[PersonalOperations, ?, ?] = declare(Notes)
    val showNote: Catalogue.Declared[PersonalOperations, ?, ?] = declare(ShowNote)
    val addNote: Catalogue.Declared[PersonalOperations, ?, ?] = declare(AddNote)
    val editNote: Catalogue.Declared[PersonalOperations, ?, ?] = declare(EditNote)
    val removeNote: Catalogue.Declared[PersonalOperations, ?, ?] = declare(RemoveNote)
    val reading: Catalogue.Declared[PersonalOperations, ?, ?] = declare(Reading)
    val markRead: Catalogue.Declared[PersonalOperations, ?, ?] = declare(MarkRead)
    val markOpened: Catalogue.Declared[PersonalOperations, ?, ?] = declare(MarkOpened)
    val unread: Catalogue.Declared[PersonalOperations, ?, ?] = declare(Unread)
    val markSeen: Catalogue.Declared[PersonalOperations, ?, ?] = declare(MarkSeen)
    val counters: Catalogue.Declared[PersonalOperations, ?, ?] = declare(Counters)
    Vector(bookmarks, addBookmark, editBookmark, removeBookmark, notes, showNote, addNote, editNote, removeNote) ++
      Vector(reading, markRead, markOpened, unread, markSeen, counters)

  private given kinds: Codec[String, Target.Kind, CodecFormat.TextPlain] =
    Operation.word(Target.Kind.values.toSeq)

  def bookmarksJson: JsonValueCodec[Vector[Bookmark]] = summon[KindlingsJsonValueCodec[Vector[Bookmark]]]

  private def listedShape: KindlingsSchema[Vector[Bookmark]] = summon[KindlingsSchema[Vector[Bookmark]]]

  private def kindQuery =
    query[Option[Target.Kind]]("kind")
      .description("only these: source, article, event, place, picture, goal, view, point, period")

  private def wordsHeld: String = "words its name, its label or its text holds"

  private def howMany: String = "how many (default 200, at most 1000)"

  private given shows: Codec[String, ReadMark.Show, CodecFormat.TextPlain] =
    Operation.word(ReadMark.Show.values.toSeq)

  def readingJson: JsonValueCodec[Vector[ReadMark]] = summon[KindlingsJsonValueCodec[Vector[ReadMark]]]

  private def marksShape: KindlingsSchema[Vector[ReadMark]] = summon[KindlingsSchema[Vector[ReadMark]]]

  private def notesListed: JsonValueCodec[Vector[Note]] = summon[KindlingsJsonValueCodec[Vector[Note]]]

  private def notesShape: KindlingsSchema[Vector[Note]] = summon[KindlingsSchema[Vector[Note]]]

  private def bySomeone: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale("a person keeps their own bookmarks; an agent reads them and never changes them")
    )

  private def forThePerson: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale("what a person has read guides their own pages and commands; master offered no agent a reading tool")
    )

  private def forThePage: Surfaces =
    Surfaces.Only(
      NonEmptyVector.one(Surface.Rest),
      Rationale(
        "the web page marks a board's window read when the person opens it; master offered it to no agent and no command"
      )
    )

  def operation[I, O](declared: PersonalOperations[I, O]): Operation[I, O] = declared match
    case Bookmarks =>
      Operation(
        id = Operation.Id("bookmarks"),
        summary = Operation.Summary("the person's bookmarks, newest first"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .triple(
              Input.query(kindQuery),
              Input.query(query[Option[Bookmark.Words]]("q").description(wordsHeld)),
              Input.query(query[Option[Bookmark.Limit]]("limit").description(howMany))
            )
            .at("api", "bookmarks"),
          Output.body(Operation.json[Vector[Bookmark]](using bookmarksJson, listedShape))
        )
      )
    case AddBookmark =>
      Operation(
        id = Operation.Id("bookmark_add"),
        summary = Operation.Summary("bookmark an item, a place on the map, a map view or a period"),
        surfaces = bySomeone,
        exchange = Exchange.post(
          Input.body(Operation.json[Bookmark.New]).at("api", "bookmarks"),
          Output.body(Operation.json[Bookmark])
        )
      )
    case EditBookmark =>
      Operation(
        id = Operation.Id("bookmark_edit"),
        summary = Operation.Summary("change a bookmark's label"),
        surfaces = bySomeone,
        exchange = Exchange.patch(
          Input.pair(
            Input.capture(path[Bookmark.Id]("id")).at("api", "bookmarks"),
            Input.body(Operation.json[Bookmark.Edit])
          ),
          Output.body(Operation.json[Bookmark])
        )
      )
    case RemoveBookmark =>
      Operation(
        id = Operation.Id("bookmark_remove"),
        summary = Operation.Summary("remove a bookmark; it is answered as it was"),
        surfaces = bySomeone,
        exchange = Exchange.delete(
          Input.capture(path[Bookmark.Id]("id")).at("api", "bookmarks"),
          Output.body(Operation.json[Bookmark])
        )
      )
    case Notes =>
      Operation(
        id = Operation.Id("notes"),
        summary = Operation.Summary("the person's notes, the latest edited first"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .quadruple(
              Input.query(kindQuery),
              Input.query(query[Option[Target.Key]]("id").description("the item's key")),
              Input.query(query[Option[Note.Words]]("q").description(wordsHeld)),
              Input.query(query[Option[Note.Limit]]("limit").description(howMany))
            )
            .at("api", "notes"),
          Output.body(Operation.json[Vector[Note]](using notesListed, notesShape))
        )
      )
    case ShowNote =>
      Operation(
        id = Operation.Id("note"),
        summary = Operation.Summary("one of the person's notes"),
        surfaces = Surfaces.All,
        exchange =
          Exchange.get(Input.capture(path[Note.Id]("id")).at("api", "notes"), Output.body(Operation.json[Note]))
      )
    case AddNote =>
      Operation(
        id = Operation.Id("note_add"),
        summary = Operation.Summary("write a note on an item or a place on the map"),
        surfaces = bySomeone,
        exchange =
          Exchange.post(Input.body(Operation.json[Note.New]).at("api", "notes"), Output.body(Operation.json[Note]))
      )
    case EditNote =>
      Operation(
        id = Operation.Id("note_edit"),
        summary = Operation.Summary("replace a note's text; refused if it changed since ifUpdatedAt"),
        surfaces = bySomeone,
        exchange = Exchange.patch(
          Input.pair(Input.capture(path[Note.Id]("id")).at("api", "notes"), Input.body(Operation.json[Note.Edit])),
          Output.body(Operation.json[Note])
        )
      )
    case RemoveNote =>
      Operation(
        id = Operation.Id("note_remove"),
        summary = Operation.Summary("remove a note; it is answered as it was"),
        surfaces = bySomeone,
        exchange =
          Exchange.delete(Input.capture(path[Note.Id]("id")).at("api", "notes"), Output.body(Operation.json[Note]))
      )
    case Reading =>
      Operation(
        id = Operation.Id("reading"),
        summary = Operation.Summary("what the person has read or opened, the latest first"),
        surfaces = forThePerson,
        exchange = Exchange.get(
          Input
            .triple(
              Input.query(kindQuery),
              Input.query(query[Option[ReadMark.Show]]("show").description("read (default), opened or all")),
              Input.query(query[Option[ReadMark.Limit]]("limit").description(howMany))
            )
            .at("api", "reading"),
          Output.body(Operation.json[Vector[ReadMark]](using readingJson, marksShape))
        )
      )
    case MarkRead =>
      Operation(
        id = Operation.Id("reading_set"),
        summary = Operation.Summary("mark a source or an article read or unread"),
        surfaces = bySomeone,
        exchange = Exchange.put(
          Input.body(Operation.json[ReadMark.Set]).at("api", "reading"),
          Output.body(Operation.json[ReadMark])
        )
      )
    case MarkOpened =>
      Operation(
        id = Operation.Id("reading_opened"),
        summary = Operation.Summary("record that a source or an article was opened"),
        surfaces = bySomeone,
        exchange = Exchange.post(
          Input.body(Operation.json[ReadOpened]).at("api", "reading", "opened"),
          Output.body(Operation.json[ReadMark])
        )
      )
    case Unread =>
      Operation(
        id = Operation.Id("reading_unread"),
        summary = Operation.Summary("the sources or articles the person has not read, by title"),
        surfaces = forThePerson,
        exchange = Exchange.get(
          Input
            .triple(
              Input.query(kindQuery),
              Input.query(query[Option[ReadMark.Limit]]("limit").description(howMany)),
              Input.query(query[Option[UnreadPage.Offset]]("offset").description("the first row of the page"))
            )
            .at("api", "reading", "unread"),
          Output.body(Operation.json[UnreadPage])
        )
      )
    case MarkSeen =>
      Operation(
        id = Operation.Id("mark_seen"),
        summary = Operation.Summary("mark a board's window read at a time, now if none; a mark only moves forward"),
        surfaces = forThePage,
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[Seen.Board]("board")).at("api", "ui", "seen"),
            Input.body(Operation.json[Seen.Mark])
          ),
          Output.body(Operation.json[Seen.Counters])
        )
      )
    case Counters =>
      Operation(
        id = Operation.Id("ui_counters"),
        summary = Operation.Summary(
          "the header's board badges: for each board its count (tasks, approvals, acquire), when it last changed, " +
            "when the person last opened it and whether it changed since"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.one(Surface.Rest),
          Rationale("the web page's header polls the boards' badges; master offered them to no agent and no command")
        ),
        exchange = Exchange.get(Input.empty.at("api", "ui", "counters"), Output.body(Operation.json[Seen.Counters]))
      )

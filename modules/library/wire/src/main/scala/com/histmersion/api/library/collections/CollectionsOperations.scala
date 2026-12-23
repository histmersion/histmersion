package com.histmersion
package api.library.collections

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Projection,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import api.library.Citekey
import api.library.acquisition.Ingested
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.{path, query}

sealed trait CollectionsOperations[I, O]

object CollectionsOperations extends Catalogue[CollectionsOperations], Rendered[CollectionsOperations]:
  case object List extends CollectionsOperations[Unit, Vector[Collection.Info]] with Requires[Permission.LibraryRead]
  case object Info extends CollectionsOperations[Collection.Name, Collection.Info] with Requires[Permission.LibraryRead]
  case object Search
      extends CollectionsOperations[
        (Collection.Name, Option[Collection.Text], Option[Collection.Limit], Option[Collection.Flag]),
        Collection.Search
      ]
      with Requires[Permission.LibraryRead]
  case object Import
      extends CollectionsOperations[(Collection.Name, Collection.Import), Collection.Imported]
      with Requires[Permission.LibraryWrite]
  case object Link
      extends CollectionsOperations[(Collection.Name, Collection.Link), Collection.Linked]
      with Requires[Permission.LibraryWrite]
  case object Push
      extends CollectionsOperations[(Collection.Name, Collection.Push), Collection.Pushed]
      with Requires[Permission.LibraryWrite]
  case object Update
      extends CollectionsOperations[(Collection.Name, Collection.Update), Collection.Updated]
      with Requires[Permission.LibraryWrite]
  case object SetFields
      extends CollectionsOperations[(Collection.Name, Collection.SetFields), Collection.SetDone]
      with Requires[Permission.LibraryWrite]
  case object Gaps
      extends CollectionsOperations[(Collection.Name, Option[Collection.Limit]), Collection.Gaps]
      with Requires[Permission.LibraryRead]
  case object Sync
      extends CollectionsOperations[(Collection.Name, Collection.Apply), Collection.Sync]
      with Requires[Permission.LibraryWrite]
  case object CalibreGaps
      extends CollectionsOperations[Option[Collection.Limit], Collection.Export.Listed]
      with Requires[Permission.LibraryRead]
  case object Audit
      extends CollectionsOperations[Collection.Name, Collection.Audit]
      with Requires[Permission.LibraryRead]
  case object UpdateAll
      extends CollectionsOperations[(Collection.Name, Collection.Apply), Collection.UpdateAll]
      with Requires[Permission.LibraryWrite]
  case object CalibreMeta
      extends CollectionsOperations[Citekey, Collection.Export]
      with Requires[Permission.LibraryRead]
  case object CalibrePushed
      extends CollectionsOperations[Collection.CalibrePush, Collection.Recorded]
      with Requires[Permission.LibraryWrite]
  case object CalibreReceive
      extends CollectionsOperations[Collection.Receive, Collection.Imported]
      with Requires[Permission.LibraryWrite]
  case object CalibreAudit
      extends CollectionsOperations[Collection.Snapshot, Collection.Audit]
      with Requires[Permission.LibraryRead]
  case object ArchiveSearch
      extends CollectionsOperations[(Collection.Text, Option[Collection.Limit]), Archive.Search]
      with Requires[Permission.LibraryRead]
  case object ArchiveInfo
      extends CollectionsOperations[Collection.Id, Archive.Item]
      with Requires[Permission.LibraryRead]
  case object ArchiveImport
      extends CollectionsOperations[Archive.Import, Ingested]
      with Requires[Permission.LibraryWrite]

  def operations: Vector[Catalogue.Declared[CollectionsOperations, ?, ?]] =
    val list: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(List)
    val info: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(Info)
    val search: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(Search)
    val imported: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(Import)
    val link: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(Link)
    val push: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(Push)
    val update: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(Update)
    val set: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(SetFields)
    val gaps: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(Gaps)
    val sync: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(Sync)
    val pending: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(CalibreGaps)
    val meta: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(CalibreMeta)
    val recorded: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(CalibrePushed)
    val archiveSearch: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(ArchiveSearch)
    val archiveInfo: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(ArchiveInfo)
    val archiveImport: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(ArchiveImport)
    val audit: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(Audit)
    val updateAll: Catalogue.Declared[CollectionsOperations, ?, ?] = declare(UpdateAll)
    Vector(
      list,
      info,
      search,
      imported,
      link,
      push,
      update,
      set,
      gaps,
      sync,
      pending,
      meta,
      recorded,
      archiveSearch,
      archiveInfo,
      archiveImport,
      audit,
      updateAll,
      declare(CalibreReceive),
      declare(CalibreAudit)
    )

  override def words[I, O](declared: CollectionsOperations[I, O]): Vector[Command.Word] = declared match
    case List           => Vector(Command.Word("library"), Command.Word("list"))
    case Info           => Vector(Command.Word("library"), Command.Word("info"))
    case Search         => Vector(Command.Word("library"), Command.Word("search"))
    case Import         => Vector(Command.Word("library"), Command.Word("import"))
    case Link           => Vector(Command.Word("library"), Command.Word("link"))
    case Push           => Vector(Command.Word("library"), Command.Word("push"))
    case Update         => Vector(Command.Word("library"), Command.Word("update"))
    case SetFields      => Vector(Command.Word("library"), Command.Word("set"))
    case Gaps           => Vector(Command.Word("library"), Command.Word("gaps"))
    case Sync           => Vector(Command.Word("library"), Command.Word("sync"))
    case CalibreGaps    => Vector(Command.Word("calibre"), Command.Word("gaps"))
    case CalibreMeta    => Vector(Command.Word("calibre"), Command.Word("meta"))
    case CalibrePushed  => Vector(Command.Word("calibre"), Command.Word("pushed"))
    case CalibreReceive => Vector(Command.Word("calibre"), Command.Word("receive"))
    case CalibreAudit   => Vector(Command.Word("calibre"), Command.Word("audit-local"))
    case ArchiveSearch  => Vector(Command.Word("archive"), Command.Word("search"))
    case ArchiveInfo    => Vector(Command.Word("archive"), Command.Word("info"))
    case ArchiveImport  => Vector(Command.Word("archive"), Command.Word("import"))
    case Audit          => Vector(Command.Word("library"), Command.Word("audit"))
    case UpdateAll      => Vector(Command.Word("library"), Command.Word("update-all"))

  override def projection[I, O](declared: CollectionsOperations[I, O]): Option[Projection] = declared match
    case Import =>
      Some(
        Projection(
          switches = Vector(Command.Parameter.Name("convert")),
          fields = Vector(
            field(Command.Parameter.Name("id"), Projection.Encoding.Text),
            field(Command.Parameter.Name("citekey"), Projection.Encoding.Text),
            field(Command.Parameter.Name("format"), Projection.Encoding.Text),
            Projection.Field(
              Command.Parameter.Name("acquire-item"),
              Vector(Command.Parameter.Name("acquireItem")),
              Projection.Encoding.Json
            )
          ),
          confirmation = None,
          job = None
        )
      )
    case Push =>
      Some(
        Projection(
          switches = Vector(Command.Parameter.Name("replace")),
          fields = Vector(
            field(Command.Parameter.Name("citekey"), Projection.Encoding.Text),
            field(Command.Parameter.Name("file"), Projection.Encoding.Text)
          ),
          confirmation = None,
          job = None
        )
      )
    case List | Info | Search | Link | Update | SetFields | Gaps | Sync | CalibreGaps | CalibreMeta | CalibrePushed |
        CalibreReceive | CalibreAudit | ArchiveSearch | ArchiveInfo | ArchiveImport | Audit | UpdateAll =>
      None

  private def field(name: Command.Parameter.Name, encoding: Projection.Encoding): Projection.Field =
    Projection.Field(name, Vector(name), encoding)

  def markdown[I, O](declared: CollectionsOperations[I, O], asked: I, answer: O): Markdown =
    CollectionMarkdown.of(declared, answer)

  private def named: Input[Collection.Name] = Input.capture(path[Collection.Name]("name")).at("api", "collections")

  def operation[I, O](declared: CollectionsOperations[I, O]): Operation[I, O] = declared match
    case CalibreReceive =>
      Operation(
        Operation.Id("calibre_receive"),
        Operation.Summary("import metadata supplied by a CLI-side collection provider"),
        localProvider,
        Exchange.post(
          Input.body(Operation.json[Collection.Receive]).at("api", "acquire", "calibre", "receive"),
          Output.body(Operation.json[Collection.Imported])
        )
      )
    case CalibreAudit =>
      Operation(
        Operation.Id("calibre_audit_local"),
        Operation.Summary("audit corpus links against a CLI-side collection snapshot"),
        localProvider,
        Exchange.post(
          Input.body(Operation.json[Collection.Snapshot]).at("api", "acquire", "calibre", "audit"),
          Output.body(Operation.json[Collection.Audit])
        )
      )
    case Audit =>
      Operation(
        Operation.Id("collection_audit"),
        Operation.Summary("audit linked Calibre records against collection metadata"),
        Surfaces.All,
        Exchange.get(named.followedBy("audit"), Output.body(Operation.json[Collection.Audit]))
      )
    case UpdateAll =>
      Operation(
        Operation.Id("collection_update_all"),
        Operation.Summary("preview or apply metadata updates for linked Calibre entries"),
        Surfaces.All,
        Exchange.post(
          Input.pair(named.followedBy("update-all"), Input.body(Operation.json[Collection.Apply])),
          Output.body(Operation.json[Collection.UpdateAll])
        )
      )
    case List =>
      Operation(
        Operation.Id("collection_list"),
        Operation.Summary("the registered source collections and their reachability"),
        Surfaces.All,
        Exchange.get(
          Input.empty.at("api", "collections"),
          Output.body(
            Operation.json[Vector[Collection.Info]](using
              summon[KindlingsJsonValueCodec[Vector[Collection.Info]]],
              summon[KindlingsSchema[Vector[Collection.Info]]]
            )
          )
        )
      )
    case Info =>
      Operation(
        Operation.Id("collection_info"),
        Operation.Summary("one source collection and its capabilities"),
        Surfaces.All,
        Exchange.get(named, Output.body(Operation.json[Collection.Info]))
      )
    case Search =>
      Operation(
        Operation.Id("collection_search"),
        Operation.Summary("search a collection, optionally excluding linked entries"),
        Surfaces.All,
        Exchange.get(
          Input.quadruple(
            named.followedBy("search"),
            Input.query(query[Option[Collection.Text]]("q")),
            Input.query(query[Option[Collection.Limit]]("limit")),
            Input.query(query[Option[Collection.Flag]]("unlinked"))
          ),
          Output.body(Operation.json[Collection.Search])
        )
      )
    case Import =>
      Operation(
        Operation.Id("collection_import"),
        Operation.Summary(
          "import collection metadata and optionally queue its original for OCR, closing acquireItem when it is stored"
        ),
        Surfaces.All,
        Exchange.post(
          Input.pair(named.followedBy("import"), Input.body(Operation.json[Collection.Import])),
          Output.body(Operation.json[Collection.Imported])
        )
      )
    case Link =>
      Operation(
        Operation.Id("collection_link"),
        Operation.Summary("link a source to an existing Calibre entry"),
        Surfaces.All,
        Exchange.post(
          Input.pair(named.followedBy("link"), Input.body(Operation.json[Collection.Link])),
          Output.body(Operation.json[Collection.Linked])
        )
      )
    case Push =>
      Operation(
        Operation.Id("collection_push"),
        Operation.Summary(
          "push a source's stored original and metadata to Calibre; the CLI's own collection pushes a local file instead"
        ),
        Surfaces.All,
        Exchange.post(
          Input.pair(named.followedBy("push"), Input.body(Operation.json[Collection.Push])),
          Output.body(Operation.json[Collection.Pushed])
        )
      )
    case Update =>
      Operation(
        Operation.Id("collection_update"),
        Operation.Summary("update one linked Calibre entry from the source record"),
        Surfaces.All,
        Exchange.post(
          Input.pair(named.followedBy("update"), Input.body(Operation.json[Collection.Update])),
          Output.body(Operation.json[Collection.Updated])
        )
      )
    case SetFields =>
      Operation(
        Operation.Id("collection_set"),
        Operation.Summary("set explicit Calibre metadata fields"),
        Surfaces.All,
        Exchange.post(
          Input.pair(named.followedBy("set"), Input.body(Operation.json[Collection.SetFields])),
          Output.body(Operation.json[Collection.SetDone])
        )
      )
    case Gaps =>
      Operation(
        Operation.Id("collection_gaps"),
        Operation.Summary("sources with originals that are not linked to Calibre"),
        Surfaces.All,
        Exchange.get(
          Input.pair(named.followedBy("gaps"), Input.query(query[Option[Collection.Limit]]("limit"))),
          Output.body(Operation.json[Collection.Gaps])
        )
      )
    case Sync =>
      Operation(
        Operation.Id("collection_sync"),
        Operation.Summary("preview or push unlinked stored originals to Calibre"),
        Surfaces.All,
        Exchange.post(
          Input.pair(named.followedBy("sync"), Input.body(Operation.json[Collection.Apply])),
          Output.body(Operation.json[Collection.Sync])
        )
      )
    case CalibreGaps =>
      Operation(
        Operation.Id("calibre_gaps"),
        Operation.Summary("unlinked records for a CLI-side collection provider"),
        Surfaces.All,
        Exchange.get(
          Input.query(query[Option[Collection.Limit]]("limit")).at("api", "acquire", "calibre", "gaps"),
          Output.body(Operation.json[Collection.Export.Listed])
        )
      )
    case CalibreMeta =>
      Operation(
        Operation.Id("calibre_meta"),
        Operation.Summary("source metadata for a CLI-side collection provider"),
        Surfaces.All,
        Exchange.get(
          Input.query(query[Citekey]("citekey")).at("api", "acquire", "calibre", "meta"),
          Output.body(Operation.json[Collection.Export])
        )
      )
    case CalibrePushed =>
      Operation(
        Operation.Id("calibre_pushed"),
        Operation.Summary("record the id a CLI-side provider added to Calibre"),
        Surfaces.All,
        Exchange.post(
          Input.body(Operation.json[Collection.CalibrePush]).at("api", "acquire", "calibre", "pushed"),
          Output.body(Operation.json[Collection.Recorded])
        )
      )
    case ArchiveSearch =>
      Operation(
        Operation.Id("archive_search"),
        Operation.Summary("search archive.org's public texts and lending catalogue"),
        Surfaces.All,
        Exchange.get(
          Input
            .pair(Input.query(query[Collection.Text]("q")), Input.query(query[Option[Collection.Limit]]("rows")))
            .at("api", "acquire", "archive", "search"),
          Output.body(Operation.json[Archive.Search])
        )
      )
    case ArchiveInfo =>
      Operation(
        Operation.Id("archive_info"),
        Operation.Summary("archive.org metadata and downloadable formats"),
        Surfaces.All,
        Exchange.get(
          Input.query(query[Collection.Id]("id")).at("api", "acquire", "archive", "info"),
          Output.body(Operation.json[Archive.Item])
        )
      )
    case ArchiveImport =>
      Operation(
        Operation.Id("archive_import"),
        Operation.Summary("import a public archive.org item; lending-only items are refused"),
        Surfaces.All,
        Exchange.post(
          Input.body(Operation.json[Archive.Import]).at("api", "acquire", "archive", "import"),
          Output.body(Operation.json[Ingested])
        )
      )

  private def localProvider: Surfaces = Surfaces.Only(
    NonEmptyVector.one(Surface.Rest),
    Rationale("the CLI supplies its local provider's metadata over HTTP; file bytes use the existing ingest endpoint")
  )

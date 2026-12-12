package com.histmersion.api.library.acquisition

import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rendered,
  Requires,
  Surfaces
}
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import sttp.tapir.query

sealed trait DiscoveryOperations[I, O]

object DiscoveryOperations extends Catalogue[DiscoveryOperations], Rendered[DiscoveryOperations]:
  def markdown[I, O](declared: DiscoveryOperations[I, O], asked: I, answer: O): Markdown =
    DiscoveryMarkdown.of(declared, answer)

  case object Discover
      extends DiscoveryOperations[
        (
            Discovered.Text,
            Option[Discovered.Held],
            Option[Year],
            Option[Discovered.Sort],
            Option[Discovered.Limit]
        ),
        Discovered
      ]
      with Requires[Permission.LibraryRead]
  case object Meta extends DiscoveryOperations[Discovered.Text, Discovered.Work] with Requires[Permission.LibraryRead]
  case object Wikirefs
      extends DiscoveryOperations[Discovered.Text, Discovered.Wikirefs]
      with Requires[Permission.LibraryRead]
  case object References extends DiscoveryOperations[Requested.References, Cited] with Requires[Permission.LibraryWrite]
  case object Followups extends DiscoveryOperations[Requested.Followups, Citing] with Requires[Permission.LibraryWrite]
  case object Assess extends DiscoveryOperations[Requested.Assessment, Assessed] with Requires[Permission.LibraryWrite]
  case object Retractions extends DiscoveryOperations[Unit, Assessed.Mirror] with Requires[Permission.LibraryRead]
  case object Refresh extends DiscoveryOperations[Unit, Assessed.Mirror] with Requires[Permission.LibraryWrite]

  override def words[I, O](declared: DiscoveryOperations[I, O]): Vector[Command.Word] = declared match
    case Discover    => Vector(Command.Word("discover"), Command.Word("search"))
    case Meta        => Vector(Command.Word("discover"), Command.Word("meta"))
    case Wikirefs    => Vector(Command.Word("discover"), Command.Word("wikirefs"))
    case References  => Vector(Command.Word("refs"))
    case Followups   => Vector(Command.Word("followups"))
    case Assess      => Vector(Command.Word("assess"))
    case Retractions => Vector(Command.Word("assess"), Command.Word("retractions"))
    case Refresh     => Vector(Command.Word("assess"), Command.Word("update-retractions"))

  def operations: Vector[Catalogue.Declared[DiscoveryOperations, ?, ?]] =
    val discover: Catalogue.Declared[DiscoveryOperations, ?, ?] = declare(Discover)
    val meta: Catalogue.Declared[DiscoveryOperations, ?, ?] = declare(Meta)
    val wikirefs: Catalogue.Declared[DiscoveryOperations, ?, ?] = declare(Wikirefs)
    val references: Catalogue.Declared[DiscoveryOperations, ?, ?] = declare(References)
    val followups: Catalogue.Declared[DiscoveryOperations, ?, ?] = declare(Followups)
    val assess: Catalogue.Declared[DiscoveryOperations, ?, ?] = declare(Assess)
    val retractions: Catalogue.Declared[DiscoveryOperations, ?, ?] = declare(Retractions)
    val refresh: Catalogue.Declared[DiscoveryOperations, ?, ?] = declare(Refresh)
    Vector(discover, meta, wikirefs, references, followups, assess, retractions, refresh)

  def operation[I, O](declared: DiscoveryOperations[I, O]): Operation[I, O] = declared match
    case Discover =>
      Operation(
        id = Operation.Id("discover"),
        summary = Operation.Summary("search OpenAlex (Crossref if it fails) for literature to ingest"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .quintuple(
              Input.query(query[Discovered.Text]("q")),
              Input.query(query[Option[Discovered.Held]]("notInDb")),
              Input.query(query[Option[Year]]("since")),
              Input.query(query[Option[Discovered.Sort]]("sort")),
              Input.query(query[Option[Discovered.Limit]]("limit"))
            )
            .at("api", "acquire", "discover"),
          Output.body(Operation.json[Discovered])
        )
      )
    case Meta =>
      Operation(
        id = Operation.Id("work_meta"),
        summary = Operation.Summary("a work's normalised metadata by its DOI, arXiv id or citekey"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.query(query[Discovered.Text]("id")).at("api", "acquire", "meta"),
          Output.body(Operation.json[Discovered.Work])
        )
      )
    case Wikirefs =>
      Operation(
        id = Operation.Id("wikirefs"),
        summary = Operation.Summary("the DOIs and arXiv ids a Wikipedia article cites, and which the corpus holds"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.query(query[Discovered.Text]("url")).at("api", "acquire", "wikirefs"),
          Output.body(Operation.json[Discovered.Wikirefs])
        )
      )
    case References =>
      Operation(
        id = Operation.Id("refs"),
        summary = Operation.Summary("the reference list a paper deposited, resolved against the corpus"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[Requested.References]).at("api", "acquire", "refs"),
          Output.body(Operation.json[Cited])
        )
      )
    case Followups =>
      Operation(
        id = Operation.Id("followups"),
        summary = Operation.Summary("the papers citing one, with intents and a proposed edge kind"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[Requested.Followups]).at("api", "acquire", "followups"),
          Output.body(Operation.json[Citing])
        )
      )
    case Assess =>
      Operation(
        id = Operation.Id("assess"),
        summary =
          Operation.Summary("a paper's retraction, correction and impact verdict, recorded for a stored source"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.body(Operation.json[Requested.Assessment]).at("api", "acquire", "assess"),
          Output.body(Operation.json[Assessed])
        )
      )
    case Retractions =>
      Operation(
        id = Operation.Id("retractions"),
        summary = Operation.Summary("the local Retraction Watch mirror: its rows and its refresh"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.empty.at("api", "acquire", "retractions"),
          Output.body(Operation.json[Assessed.Mirror])
        )
      )
    case Refresh =>
      Operation(
        id = Operation.Id("update_retractions"),
        summary = Operation.Summary("start refreshing the local Retraction Watch mirror"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.empty.at("api", "acquire", "retractions"),
          Output.body(Operation.json[Assessed.Mirror])
        )
      )

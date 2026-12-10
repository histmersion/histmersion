package com.histmersion.api.catalogue.periods

import com.histmersion.api.kernel.Markdown
import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.operation.{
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
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{path, query, stringBody, Codec, CodecFormat, EndpointIO}

sealed trait PeriodsOperations[I, O]

object PeriodsOperations extends Catalogue[PeriodsOperations], Rendered[PeriodsOperations]:
  case object Search
      extends PeriodsOperations[
        (Option[PeriodsOperations.Query], Option[PeriodsOperations.Region], Option[Year], Option[Year]),
        Vector[HistoricalPeriod]
      ]
      with Requires[Permission.CatalogueRead]
  case object Show
      extends PeriodsOperations[HistoricalPeriod.Id, HistoricalPeriod.Detail]
      with Requires[Permission.CatalogueRead]
  case object Seed
      extends PeriodsOperations[Option[PeriodsOperations.Replace], HistoricalPeriod.ImportResult]
      with Requires[Permission.CatalogueWrite]
  case object Import
      extends PeriodsOperations[
        (Vector[PeriodsOperations.Collection], Option[Dataset], PeriodsOperations.DatasetBody),
        HistoricalPeriod.ImportResult
      ]
      with Requires[Permission.CatalogueWrite]
  case object Fetch
      extends PeriodsOperations[
        (PeriodsOperations.Source, Vector[PeriodsOperations.Collection]),
        HistoricalPeriod.ImportResult
      ]
      with Requires[Permission.CatalogueWrite]

  override def words[I, O](declared: PeriodsOperations[I, O]): Vector[Command.Word] = declared match
    case Search => Vector(Command.Word("periods"), Command.Word("search"))
    case Show   => Vector(Command.Word("periods"), Command.Word("show"))
    case Seed   => Vector(Command.Word("periods"), Command.Word("seed"))
    case Import => Vector(Command.Word("periods"), Command.Word("import"))
    case Fetch  => Vector(Command.Word("periods"), Command.Word("fetch"))

  def operations: Vector[Catalogue.Declared[PeriodsOperations, ?, ?]] =
    val search: Catalogue.Declared[PeriodsOperations, ?, ?] = declare(Search)
    val show: Catalogue.Declared[PeriodsOperations, ?, ?] = declare(Show)
    val seed: Catalogue.Declared[PeriodsOperations, ?, ?] = declare(Seed)
    val imported: Catalogue.Declared[PeriodsOperations, ?, ?] = declare(Import)
    val fetch: Catalogue.Declared[PeriodsOperations, ?, ?] = declare(Fetch)
    Vector(search, show, seed, imported, fetch)

  def markdown[I, O](declared: PeriodsOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Search => HistoricalPeriod.markdownList(answer)
    case Show   => answer.markdown
    case Seed   => answer.markdown
    case Import => answer.markdown
    case Fetch  => answer.markdown

  private given replaceCodec: Codec[String, Replace, CodecFormat.TextPlain] =
    Operation.word(Replace.values.toSeq)

  private given datasetCodec: Codec[String, Dataset, CodecFormat.TextPlain] =
    Operation.word(Dataset.values.toSeq)

  private def listed: JsonValueCodec[Vector[HistoricalPeriod]] =
    summon[KindlingsJsonValueCodec[Vector[HistoricalPeriod]]]

  private def listedShape: KindlingsSchema[Vector[HistoricalPeriod]] =
    summon[KindlingsSchema[Vector[HistoricalPeriod]]]

  private def bySomeone: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale("the timeline presets are read with catalogue.read; seeding, importing and fetching are writes")
    )

  def operation[I, O](declared: PeriodsOperations[I, O]): Operation[I, O] = declared match
    case Search =>
      Operation(
        id = Operation.Id("periods"),
        summary = Operation.Summary("named periods (PeriodO definitions), searched by label, region or time span"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .quadruple(
              Input.query(query[Option[Query]]("q").description("label substring, case-insensitive, e.g. Minoan")),
              Input.query(query[Option[Region]]("region").description("exact region, case-insensitive, e.g. Crete")),
              Input.query(query[Option[Year]]("from").description("signed year the period must reach (BCE negative)")),
              Input.query(query[Option[Year]]("to").description("signed year the period must start by"))
            )
            .at("api", "periods"),
          Output.body(Operation.json[Vector[HistoricalPeriod]](using listed, listedShape))
        )
      )
    case Show =>
      Operation(
        id = Operation.Id("period"),
        summary = Operation.Summary("one period: its span, authority, what it is part of and its divisions"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.capture(path[HistoricalPeriod.Id]("id")).at("api", "periods"),
          Output.body(Operation.json[HistoricalPeriod.Detail])
        )
      )
    case Seed =>
      Operation(
        id = Operation.Id("periods_seed"),
        summary =
          Operation.Summary("import the period presets bundled with the server (a curated PeriodO subset); idempotent"),
        surfaces = bySomeone,
        exchange = Exchange.post(
          Input
            .query(
              query[Option[Replace]]("replace")
                .description("also delete the seed periods the bundled seed no longer has")
            )
            .at("api", "periods", "seed"),
          Output.body(Operation.json[HistoricalPeriod.ImportResult])
        )
      )
    case Import =>
      Operation(
        id = Operation.Id("periods_import"),
        summary = Operation.Summary(
          "upsert a PeriodO dataset of your own (a dump or a subset); its periods are this collection's"
        ),
        surfaces = bySomeone,
        exchange = Exchange.post(
          Input
            .triple(
              Input.query(
                query[Vector[Collection]]("collection").description("keep only this PeriodO authority id (repeatable)")
              ),
              Input.query(query[Option[Dataset]]("dataset").description("seed or local (default local)")),
              Input.body(DatasetBody.body)
            )
            .at("api", "periods", "import"),
          Output.body(Operation.json[HistoricalPeriod.ImportResult])
        )
      )
    case Fetch =>
      Operation(
        id = Operation.Id("periods_fetch"),
        summary =
          Operation.Summary("download PeriodO and import collections, each under one node; re-runnable and idempotent"),
        surfaces = bySomeone,
        exchange = Exchange.post(
          Input
            .pair(
              Input.query(query[Source]("source").description("the source to fetch: periodo")),
              Input.query(
                query[Vector[Collection]]("collection")
                  .description("a PeriodO authority id, e.g. p0ds9qj (repeatable; default: the configured collections)")
              )
            )
            .at("api", "periods", "fetch"),
          Output.body(Operation.json[HistoricalPeriod.ImportResult])
        )
      )

  type Query = Query.T
  object Query extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  type Collection = Collection.T
  object Collection extends Newtype[String, Pure]

  type Source = Source.T
  object Source extends Newtype[String, Pure]:
    val Periodo: Source = Source("periodo")

  enum Replace derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("true") case Replace
    @named("false") case Keep

  type DatasetBody = DatasetBody.T
  object DatasetBody extends Newtype[String, Pure]:
    def body: EndpointIO.Body[String, DatasetBody] =
      stringBody.map((text: String) => carry(text))((body: DatasetBody) => unwrap(body))

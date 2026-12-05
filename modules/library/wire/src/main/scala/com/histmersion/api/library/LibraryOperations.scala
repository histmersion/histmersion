package com.histmersion.api.library

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.operation.{Catalogue, Command, Operation, Permission, Requires, Surfaces}
import com.histmersion.api.kernel.time.Year
import com.histmersion.api.library.citations.{Contradictions, Edge, Graph, Neighbor}
import com.histmersion.api.library.sources.{Alias, Passages, Source}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.{path, query, stringToPath, Codec, CodecFormat}

sealed trait LibraryOperations[I, O]

object LibraryOperations extends Catalogue[LibraryOperations]:
  case object ShowSource
      extends LibraryOperations[(Citekey, Source.WithBody), Source.Shown]
      with Requires[Permission.LibraryRead]
  case object ShowPassages
      extends LibraryOperations[
        (Citekey, Passages.Query, Passages.Regex, Option[Passages.Count], Option[Passages.Units]),
        Passages
      ]
      with Requires[Permission.LibraryRead]
  case object Citekeys extends LibraryOperations[Unit, Vector[Citekey]] with Requires[Permission.LibraryRead]
  case object Aliases extends LibraryOperations[Unit, Vector[Alias]] with Requires[Permission.LibraryRead]
  case object Neighbors
      extends LibraryOperations[(Citekey, List[Edge.Kind]), Vector[Neighbor]]
      with Requires[Permission.LibraryRead]
  case object ShowGraph
      extends LibraryOperations[(Citekey, Option[Graph.Depth]), Graph]
      with Requires[Permission.LibraryRead]
  case object ShowContradictions
      extends LibraryOperations[(Option[Citekey], Option[Year]), Contradictions]
      with Requires[Permission.LibraryRead]

  override def words[I, O](declared: LibraryOperations[I, O]): Vector[Command.Word] = declared match
    case ShowSource                                                      => Vector(Command.Word("get"))
    case ShowPassages                                                    => Vector(Command.Word("passages"))
    case Citekeys | Aliases | Neighbors | ShowGraph | ShowContradictions => Command.Word.of(operation(declared).id)

  def operations: Vector[Catalogue.Declared[LibraryOperations, ?, ?]] =
    val source: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ShowSource)
    val passages: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ShowPassages)
    val citekeys: Catalogue.Declared[LibraryOperations, ?, ?] = declare(Citekeys)
    val aliases: Catalogue.Declared[LibraryOperations, ?, ?] = declare(Aliases)
    val neighbors: Catalogue.Declared[LibraryOperations, ?, ?] = declare(Neighbors)
    val graph: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ShowGraph)
    val contradictions: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ShowContradictions)
    Vector(source, passages, citekeys, aliases, neighbors, graph, contradictions)

  private given kinds: Codec[String, Edge.Kind, CodecFormat.TextPlain] =
    Operation.word(Edge.Kind.values.toSeq)

  private def citekeysListed: JsonValueCodec[Vector[Citekey]] = summon[KindlingsJsonValueCodec[Vector[Citekey]]]

  private def citekeysShape: KindlingsSchema[Vector[Citekey]] = summon[KindlingsSchema[Vector[Citekey]]]

  private def aliasesListed: JsonValueCodec[Vector[Alias]] = summon[KindlingsJsonValueCodec[Vector[Alias]]]

  private def aliasesShape: KindlingsSchema[Vector[Alias]] = summon[KindlingsSchema[Vector[Alias]]]

  private def neighborsListed: JsonValueCodec[Vector[Neighbor]] = summon[KindlingsJsonValueCodec[Vector[Neighbor]]]

  private def neighborsShape: KindlingsSchema[Vector[Neighbor]] = summon[KindlingsSchema[Vector[Neighbor]]]

  def operation[I, O](declared: LibraryOperations[I, O]): Operation[I, O] = declared match
    case ShowSource =>
      Operation(
        id = Operation.Id("get_source"),
        summary = Operation.Summary("one source with its findings, by citekey or a former citekey"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "sources" / path[Citekey]("citekey"))
          .in(
            query[Source.WithBody]("body")
              .default(Source.WithBody(true))
              .description("false leaves the stored scan (ocrMarkdown) out")
          )
          .out(Operation.json[Source.Shown])
      )
    case ShowPassages =>
      Operation(
        id = Operation.Id("passages"),
        summary = Operation.Summary("find text inside one source's body: the passages around each match"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "sources" / path[Citekey]("citekey") / "passages")
          .in(
            query[Passages.Query]("q")
              .description("the text to find (literal, case- and accent-insensitive), or a regex with regex=true")
          )
          .in(query[Passages.Regex]("regex").default(Passages.Regex(false)))
          .in(query[Option[Passages.Count]]("limit").description("passages shown (default and cap from config)"))
          .in(query[Option[Passages.Units]]("context").description("characters of context around a match"))
          .out(Operation.json[Passages])
      )
    case Citekeys =>
      Operation(
        id = Operation.Id("citekeys"),
        summary = Operation.Summary("every source's citekey, in byte order"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "citekeys")
          .out(Operation.json[Vector[Citekey]](using citekeysListed, citekeysShape))
      )
    case Aliases =>
      Operation(
        id = Operation.Id("source_aliases"),
        summary = Operation.Summary("the former citekeys and the sources they name now"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "source-aliases")
          .out(Operation.json[Vector[Alias]](using aliasesListed, aliasesShape))
      )
    case Neighbors =>
      Operation(
        id = Operation.Id("neighbors"),
        summary = Operation.Summary("the sources, articles and names a source cites or is cited by"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "neighbors" / path[Citekey]("citekey"))
          .in(query[List[Edge.Kind]]("kind"))
          .out(Operation.json[Vector[Neighbor]](using neighborsListed, neighborsShape))
      )
    case ShowGraph =>
      Operation(
        id = Operation.Id("graph"),
        summary = Operation.Summary("the sources around one, as nodes and links, to a depth"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "graph" / path[Citekey]("citekey"))
          .in(query[Option[Graph.Depth]]("depth"))
          .out(Operation.json[Graph])
      )
    case ShowContradictions =>
      Operation(
        id = Operation.Id("contradictions"),
        summary = Operation.Summary("the disagreeing edges, and the disputed sources no such edge touches"),
        surfaces = Surfaces.All,
        endpoint = Operation.answering.get
          .in("api" / "contradictions")
          .in(query[Option[Citekey]]("citekey"))
          .in(query[Option[Year]]("since"))
          .out(Operation.json[Contradictions])
      )

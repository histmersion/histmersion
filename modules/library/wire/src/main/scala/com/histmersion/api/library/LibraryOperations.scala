package com.histmersion
package api.library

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
import api.kernel.time.Year
import api.library.citations.{Contradictions, Edge, Graph, Neighbor, Resolved}
import api.library.formatting.FormatReport
import api.library.sources.{Alias, Passages, Source, View}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.{path, query, stringBodyUtf8AnyFormat, Codec, CodecFormat, EndpointIO}

sealed trait LibraryOperations[I, O]

object LibraryOperations extends Catalogue[LibraryOperations], Rendered[LibraryOperations]:
  def markdown[I, O](declared: LibraryOperations[I, O], asked: I, answer: O): Markdown =
    LibraryMarkdown.of(declared, answer)

  case object ShowView
      extends LibraryOperations[
        (Citekey, View.FullText, Option[View.Section], Option[View.Heading], Option[View.Offset], Option[View.Length]),
        Markdown
      ]
      with Requires[Permission.LibraryRead]
  case object ShowSource
      extends LibraryOperations[(Citekey, Source.WithBody), Source.Shown]
      with Requires[Permission.LibraryRead]
  case object ShowPassages
      extends LibraryOperations[
        (Citekey, Passages.Query, Passages.Regex, Option[Passages.Count], Option[Passages.Units]),
        Passages
      ]
      with Requires[Permission.LibraryRead]
  case object ExportSource extends LibraryOperations[Citekey, Markdown] with Requires[Permission.LibraryRead]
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
  case object PutSource
      extends LibraryOperations[(Citekey, Source.Put, Source.Strict), Source.Shown]
      with Requires[Permission.LibraryWrite]
  case object PatchSource
      extends LibraryOperations[(Citekey, Source.Patch, Source.Strict), Source.Shown]
      with Requires[Permission.LibraryWrite]
  case object LintSource extends LibraryOperations[Citekey, FormatReport] with Requires[Permission.LibraryRead]
  case object FixSourceFormat extends LibraryOperations[Citekey, FormatReport] with Requires[Permission.LibraryWrite]
  case object ResolveEdges extends LibraryOperations[Unit, Resolved] with Requires[Permission.LibraryWrite]
  case object RenameSource
      extends LibraryOperations[(Citekey, Source.Rename), Source.Renamed]
      with Requires[Permission.LibraryWrite]
  case object DeleteSource
      extends LibraryOperations[(Citekey, Source.Delete), Source.Deletion]
      with Requires[Permission.LibraryWrite]
  case object ImportSource
      extends LibraryOperations[Source.Import, Source.Imported]
      with Requires[Permission.LibraryWrite]

  override def words[I, O](declared: LibraryOperations[I, O]): Vector[Command.Word] = declared match
    case ShowView     => Vector(Command.Word("get"))
    case ShowPassages => Vector(Command.Word("passages"))
    case PutSource    => Vector(Command.Word("put"))
    case PatchSource  => Vector(Command.Word("patch"))
    case ResolveEdges => Vector(Command.Word("edges"), Command.Word("resolve"))
    case RenameSource => Vector(Command.Word("rename"))
    case DeleteSource => Vector(Command.Word("delete"))
    case ImportSource => Vector(Command.Word("import"))
    case ShowSource | ExportSource | Citekeys | Aliases | Neighbors | ShowGraph | ShowContradictions | LintSource |
        FixSourceFormat =>
      Command.Word.of(operation(declared).id)

  def operations: Vector[Catalogue.Declared[LibraryOperations, ?, ?]] =
    val view: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ShowView)
    val source: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ShowSource)
    val passages: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ShowPassages)
    val exported: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ExportSource)
    val citekeys: Catalogue.Declared[LibraryOperations, ?, ?] = declare(Citekeys)
    val aliases: Catalogue.Declared[LibraryOperations, ?, ?] = declare(Aliases)
    val neighbors: Catalogue.Declared[LibraryOperations, ?, ?] = declare(Neighbors)
    val graph: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ShowGraph)
    val contradictions: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ShowContradictions)
    val put: Catalogue.Declared[LibraryOperations, ?, ?] = declare(PutSource)
    val patch: Catalogue.Declared[LibraryOperations, ?, ?] = declare(PatchSource)
    val resolve: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ResolveEdges)
    val rename: Catalogue.Declared[LibraryOperations, ?, ?] = declare(RenameSource)
    val delete: Catalogue.Declared[LibraryOperations, ?, ?] = declare(DeleteSource)
    val lint: Catalogue.Declared[LibraryOperations, ?, ?] = declare(LintSource)
    val fixed: Catalogue.Declared[LibraryOperations, ?, ?] = declare(FixSourceFormat)
    val imported: Catalogue.Declared[LibraryOperations, ?, ?] = declare(ImportSource)
    Vector(
      view,
      source,
      passages,
      exported,
      citekeys,
      aliases,
      neighbors,
      graph,
      contradictions,
      put,
      patch,
      resolve,
      rename,
      delete,
      imported,
      lint,
      fixed
    )

  private given kinds: Codec[String, Edge.Kind, CodecFormat.TextPlain] =
    Operation.word(Edge.Kind.values.toSeq)

  private given sections: Codec[String, View.Section, CodecFormat.TextPlain] =
    Operation.word(View.Section.values.toSeq)

  private def text: EndpointIO.Body[String, Markdown] =
    stringBodyUtf8AnyFormat(summon[Codec[String, Markdown, CodecFormat.TextPlain]])

  private def citekeysListed: JsonValueCodec[Vector[Citekey]] = summon[KindlingsJsonValueCodec[Vector[Citekey]]]

  private def citekeysShape: KindlingsSchema[Vector[Citekey]] = summon[KindlingsSchema[Vector[Citekey]]]

  private def aliasesListed: JsonValueCodec[Vector[Alias]] = summon[KindlingsJsonValueCodec[Vector[Alias]]]

  private def aliasesShape: KindlingsSchema[Vector[Alias]] = summon[KindlingsSchema[Vector[Alias]]]

  private def neighborsListed: JsonValueCodec[Vector[Neighbor]] = summon[KindlingsJsonValueCodec[Vector[Neighbor]]]

  private def neighborsShape: KindlingsSchema[Vector[Neighbor]] = summon[KindlingsSchema[Vector[Neighbor]]]

  override def guidance[I, O](declared: LibraryOperations[I, O]): Option[Operation.Guidance] = declared match
    case ShowPassages =>
      Some(
        Operation.Guidance(
          "Find a word, phrase or quotation inside ONE source's full text — `grep` over its body. Returns the " +
            "passages around each match (the match in **bold**), each with its `offset` into the body and the " +
            "heading it sits under, then how many more there are. `q` is matched LITERALLY (no stemming), " +
            "case-insensitive, accents optional (`Hattusa` finds `Ḫattuša`), curly quotes and dashes as plain " +
            "ones; its words may span a line break. `regex: true` makes it a Java regex (`^`/`$` per line). " +
            "`limit` passages (default 10, max 50), `context` characters around each match (default 600, max " +
            "3000). Use it to check what a source says about a term."
        )
      )
    case Neighbors =>
      Some(
        Operation.Guidance(
          "Typed edges to/from a source: references, challenges, refutes, updates, superseded_by and the rest. " +
            "The output lists the sources it cites and is cited by (with their status), the articles, and the " +
            "names not in the corpus yet. `kind` (repeatable) filters by edge kind. An empty result is not " +
            "evidence of agreement — disagreement edges are extremely sparse in the corpus. Use `contradictions` " +
            "for a focused disagreement view, not this."
        )
      )
    case ShowGraph =>
      Some(
        Operation.Guidance(
          "Source dependency GRAPH: BFS traversal of the citation/relationship network around a source, " +
            "returning a D3-ready node+link structure. Each node carries citekey, title, year, status and BFS depth. Links " +
            "carry the edge kind. Use `depth` to control how far to walk (0–4, default 2). Edge kinds include: " +
            "references, challenges, refutes, updates, superseded_by, supersedes, confirms, cites, " +
            "foundational_for, compilation_of, review_of, verifies."
        )
      )
    case ShowContradictions =>
      Some(
        Operation.Guidance(
          "Disagreement edges and contested statuses in the corpus. With a `citekey`: its challenges/refutes/" +
            "updates/superseded_by edges in both directions, with the other side's year and status. Without: " +
            "corpus-wide — every source that has such an edge OR whose status is contested|superseded|debunked|" +
            "retracted. `since` filters on the challenging source's publication year. An empty result is not " +
            "evidence of agreement — disagreement edges are extremely sparse."
        )
      )
    case ShowView =>
      Some(
        Operation.Guidance(
          "Fetch one source by citekey. `section` selects what to return: summary (abstract), findings, " +
            "notes (the agent's article about this source), toc (table of contents: headings with byte " +
            "offsets into the body), body (the full converted text, sliceable), or all. Default returns " +
            "summary + findings + notes. `heading` returns only the body chunks under one heading " +
            "(case-insensitive prefix match). `offset`/`chars` slice the body: chars characters starting " +
            "at offset (0-based), with a trailing '…N more chars — pass offset=M' when truncated. " +
            "`fullText: true` is a shorthand for section=body without offset — capped at the configured " +
            "limit (default 60 000 chars). Bodies are large (mean 450 KB, max 5.7 MB) — to find a word or " +
            "a quotation inside one source use `passages`; otherwise prefer `search` snippets or a " +
            "`section`/`heading` slice over the full body. " +
            "Use after `search` to read what a source says — not to discover sources."
        )
      )
    case ExportSource =>
      Some(
        Operation.Guidance(
          "Render a source as the Markdown note it would be on disk: YAML frontmatter (citekey, doi, " +
            "title, authors, year, venue, status, topics, regions, tags, period_start/period_end, " +
            "summary, findings) plus the notes body. This is the git-friendly mirror of the database " +
            "and it round-trips back in through seed. To add or correct findings/tags/edges/notes on a source " +
            "that already exists, use patch_source; never re-upload the whole source."
        )
      )
    case PutSource =>
      Some(
        Operation.Guidance(
          "Create or REPLACE an entire source (metadata, summary, body, notes, topics, regions, tags, " +
            "period, findings, edges) under one citekey. Idempotent, and destructive: anything you omit " +
            "is erased and every finding is renumbered from #0. Edges are FROM this source, each " +
            "{dst,kind} (a src naming another source, or a self-edge, is refused). An unknown key is " +
            "refused, naming it. Use it only to CREATE a source or to " +
            "deliberately re-import one. To add or correct findings/tags/edges/notes on a source that already " +
            "exists, use patch_source; never re-upload the whole source."
        )
      )
    case PatchSource =>
      Some(
        Operation.Guidance(
          "Selectively enrich an existing source: send ONLY the parts you are changing; everything else " +
            "is left exactly as it is. Parts: metadata{title,authors,year,venue,doi,status,provenance," +
            "calibreId} (null CLEARS year/venue/doi/provenance/calibreId), summary, " +
            "body, notes (your compiled article about the source), topics, regions (null CLEARS them), " +
            "period{start,end} (signed years, BCE negative; null CLEARS it), tags{add,remove,replace}, " +
            "findings{add,remove(ids),replace}, " +
            "edges{add,remove} — edges FROM this source, each {dst,kind}: to record a --refutes--> b, " +
            "patch a (a src naming another source is refused). Findings keep stable ids '<citekey>#<n>', so one " +
            "can be removed or re-added individually. Pass ifUpdatedAt with the updatedAt you last read to be " +
            "told — instead of silently clobbering — when someone else changed the source meanwhile. An " +
            "unknown or misplaced key (e.g. status outside metadata) is refused, naming it and where it " +
            "belongs. The answer lists formatting problems in the summary and notes; `strict: true` " +
            "refuses a patch whose summary or notes have a formatting error. To add or correct " +
            "findings/tags/edges/notes on a source that already exists, use patch_source; never re-upload the " +
            "whole source."
        )
      )
    case RenameSource =>
      Some(
        Operation.Guidance(
          "Give a source a NEW citekey — to correct a misleading one (e.g. a year that is not the " +
            "publication year: page2024_history for a 1959 book → page1959_history). One transaction: " +
            "the findings are renumbered '<new>#<n>', every table that stores the citekey follows, and " +
            "every [[old]] link (labels and anchors kept, short forms like [[beckman2025]] included) " +
            "is rewritten in source notes/summaries. The old citekey stays an alias: every read, URL and " +
            "[[old]] still resolves to the source. Refused when the new citekey is taken (by a source, or as " +
            "an old citekey of another source) or is not link-shaped. Use it only to fix an identifier; to " +
            "change metadata (year, title) use patch_source."
        )
      )
    case ShowSource | Citekeys | Aliases | ResolveEdges | DeleteSource | ImportSource | LintSource | FixSourceFormat =>
      None

  private def listsForPages: Surfaces =
    Surfaces.Only(
      NonEmptyVector.of(Surface.Rest, Surface.Cli),
      Rationale("the whole list serves pages and scripts; an agent finds a source with search, as on master")
    )

  def operation[I, O](declared: LibraryOperations[I, O]): Operation[I, O] = declared match
    case ShowView =>
      Operation(
        id = Operation.Id("get_source"),
        summary = Operation.Summary("one source as Markdown: its record, one section, or a slice of its body"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.sextuple(
            Input.capture(path[Citekey]("citekey")).at("api", "sources").followedBy("view"),
            Input.query(
              query[View.FullText]("fullText")
                .default(View.FullText(literal = false))
                .description("true adds the stored scan, or with offset or chars a slice of the body")
            ),
            Input.query(query[Option[View.Section]]("section")),
            Input.query(
              query[Option[View.Heading]]("heading").description("only the body under headings with this prefix")
            ),
            Input.query(query[Option[View.Offset]]("offset").description("where the body slice starts")),
            Input.query(
              query[Option[View.Length]]("chars").description("how much of the body (default and cap from config)")
            )
          ),
          Output.body(text)
        )
      )
    case ShowSource =>
      Operation(
        id = Operation.Id("source"),
        summary = Operation.Summary("one source with its findings, by citekey or a former citekey"),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("the record as JSON serves pages and scripts; an agent reads a source with get_source")
        ),
        exchange = Exchange.get(
          Input.pair(
            Input.capture(path[Citekey]("citekey")).at("api", "sources"),
            Input.query(
              query[Source.WithBody]("body")
                .default(Source.WithBody(literal = true))
                .description("false leaves the stored scan (ocrMarkdown) out")
            )
          ),
          Output.body(Operation.json[Source.Shown])
        )
      )
    case ShowPassages =>
      Operation(
        id = Operation.Id("passages"),
        summary = Operation.Summary("find text inside one source's body: the passages around each match"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.quintuple(
            Input.capture(path[Citekey]("citekey")).at("api", "sources").followedBy("passages"),
            Input.query(
              query[Passages.Query]("q")
                .description("the text to find (literal, case- and accent-insensitive), or a regex with regex=true")
            ),
            Input.query(query[Passages.Regex]("regex").default(Passages.Regex(literal = false))),
            Input.query(
              query[Option[Passages.Count]]("limit").description("passages shown (default and cap from config)")
            ),
            Input.query(query[Option[Passages.Units]]("context").description("characters of context around a match"))
          ),
          Output.body(Operation.json[Passages])
        )
      )
    case ExportSource =>
      Operation(
        id = Operation.Id("export_source"),
        summary = Operation.Summary("one source as its Markdown note: YAML front matter and the notes"),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Mcp),
          Rationale("the CLI writes every note into a folder with export, the Markdown mirror (M8), as on master")
        ),
        exchange = Exchange.get(
          Input.capture(path[Citekey]("citekey")).at("api", "sources").followedBy("export"),
          Output.body(text)
        )
      )
    case Citekeys =>
      Operation(
        id = Operation.Id("citekeys"),
        summary = Operation.Summary("every source's citekey, in byte order"),
        surfaces = listsForPages,
        exchange = Exchange.get(
          Input.empty.at("api", "citekeys"),
          Output.body(Operation.json[Vector[Citekey]](using citekeysListed, citekeysShape))
        )
      )
    case Aliases =>
      Operation(
        id = Operation.Id("source_aliases"),
        summary = Operation.Summary("the former citekeys and the sources they name now"),
        surfaces = listsForPages,
        exchange = Exchange.get(
          Input.empty.at("api", "source-aliases"),
          Output.body(Operation.json[Vector[Alias]](using aliasesListed, aliasesShape))
        )
      )
    case Neighbors =>
      Operation(
        id = Operation.Id("neighbors"),
        summary = Operation.Summary("the sources, articles and names a source cites or is cited by"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.pair(
            Input.capture(path[Citekey]("citekey")).at("api", "neighbors"),
            Input.query(query[List[Edge.Kind]]("kind"))
          ),
          Output.body(Operation.json[Vector[Neighbor]](using neighborsListed, neighborsShape))
        )
      )
    case ShowGraph =>
      Operation(
        id = Operation.Id("graph"),
        summary = Operation.Summary("the sources around one, as nodes and links, to a depth"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.pair(
            Input.capture(path[Citekey]("citekey")).at("api", "graph"),
            Input.query(query[Option[Graph.Depth]]("depth"))
          ),
          Output.body(Operation.json[Graph])
        )
      )
    case ShowContradictions =>
      Operation(
        id = Operation.Id("contradictions"),
        summary = Operation.Summary("the disagreeing edges, and the disputed sources no such edge touches"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input
            .pair(Input.query(query[Option[Citekey]]("citekey")), Input.query(query[Option[Year]]("since")))
            .at("api", "contradictions"),
          Output.body(Operation.json[Contradictions])
        )
      )
    case PutSource =>
      Operation(
        id = Operation.Id("put_source"),
        summary = Operation.Summary("create a source, or replace the whole of one, under a citekey"),
        surfaces = Surfaces.All,
        exchange = Exchange.put(
          Input.triple(
            Input.capture(path[Citekey]("citekey")).at("api", "sources"),
            Input.body(Operation.json[Source.Put]),
            Input.query(query[Source.Strict]("strict").default(Source.Strict(literal = false)))
          ),
          Output.body(Operation.json[Source.Shown])
        )
      )
    case PatchSource =>
      Operation(
        id = Operation.Id("patch_source"),
        summary = Operation.Summary("change only the named parts of a source"),
        surfaces = Surfaces.All,
        exchange = Exchange.patch(
          Input.triple(
            Input.capture(path[Citekey]("citekey")).at("api", "sources"),
            Input.body(Operation.json[Source.Patch]),
            Input.query(query[Source.Strict]("strict").default(Source.Strict(literal = false)))
          ),
          Output.body(Operation.json[Source.Shown])
        )
      )
    case LintSource =>
      Operation(
        id = Operation.Id("lint_source"),
        summary = Operation.Summary("formatting problems in a source's summary and notes"),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("master's lint tool combines subjects; its source endpoints serve scripts and the CLI")
        ),
        exchange = Exchange.get(
          Input.capture(path[Citekey]("citekey")).at("api", "sources").followedBy("lint"),
          Output.body(Operation.json[FormatReport])
        )
      )
    case FixSourceFormat =>
      Operation(
        id = Operation.Id("fix_source_format"),
        summary = Operation.Summary("apply wording-safe formatting repairs to a source's summary and notes"),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("master's lint tool combines subjects; its source endpoints serve scripts and the CLI")
        ),
        exchange = Exchange.post(
          Input.capture(path[Citekey]("citekey")).at("api", "sources").followedBy("lint", "fix"),
          Output.body(Operation.json[FormatReport])
        )
      )
    case ResolveEdges =>
      Operation(
        id = Operation.Id("resolve_edges"),
        summary = Operation.Summary(
          "promote the unresolved edges whose target now names one stored source, exactly, as a former citekey " +
            "or as the one citekey it begins"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale(
            "a put or patch resolves the edges it writes; this sweep follows a batch of writes, and master offered " +
              "agents no tool for it"
          )
        ),
        exchange = Exchange.post(Input.empty.at("api", "edges", "resolve"), Output.body(Operation.json[Resolved]))
      )
    case RenameSource =>
      Operation(
        id = Operation.Id("rename_source"),
        summary = Operation.Summary("give a source a new citekey; the old one stays its alias"),
        surfaces = Surfaces.All,
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[Citekey]("citekey")).at("api", "sources").followedBy("rename"),
            Input.body(Operation.json[Source.Rename])
          ),
          Output.body(Operation.json[Source.Renamed])
        )
      )
    case DeleteSource =>
      Operation(
        id = Operation.Id("delete_source"),
        summary = Operation.Summary(
          "delete a source with its findings, edges and chunks: a dry run unless apply is true; refused while " +
            "another area's rows refer to it"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale(
            "deleting a source is the person's decision, made after reading the dry run; master offered agents no " +
              "tool for it"
          )
        ),
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[Citekey]("citekey")).at("api", "sources").followedBy("delete"),
            Input.body(Operation.json[Source.Delete])
          ),
          Output.body(Operation.json[Source.Deletion])
        )
      )
    case ImportSource =>
      Operation(
        id = Operation.Id("import_source"),
        summary = Operation.Summary(
          "write a source from its Markdown note: the YAML front matter, the notes after it and the links in it; " +
            "skipped when the stored source changed after mtime, unless force"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale(
            "a note comes from a file the person keeps, read back by the CLI; an agent writes a source with " +
              "put_source, and master offered agents no tool for it"
          )
        ),
        exchange = Exchange.post(
          Input.body(Operation.json[Source.Import]).at("api", "sources", "import"),
          Output.body(Operation.json[Source.Imported])
        )
      )

package com.histmersion
package api.library

import api.kernel.Markdown
import api.kernel.time.Year
import api.library.citations.{Contradictions, Edge, Graph, Neighbor, Resolved}
import api.library.findings.Finding
import api.library.formatting.FormatMarkdown
import api.library.sources.{Alias, Passages, Source, View}
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{writeToString, JsonValueCodec}

import java.nio.charset.StandardCharsets
import java.util.Locale

object LibraryMarkdown:
  def view(page: View): Markdown = Markdown.lines(Vector(viewed(page)))

  def of[I, O](declared: LibraryOperations[I, O], answer: O): Markdown = declared match
    case LibraryOperations.ShowView           => answer
    case LibraryOperations.ExportSource       => answer
    case LibraryOperations.ShowSource         => Markdown.lines(Vector(source(answer)))
    case LibraryOperations.PutSource          => Markdown.lines(Vector(source(answer)))
    case LibraryOperations.PatchSource        => Markdown.lines(Vector(source(answer)))
    case LibraryOperations.ShowPassages       => Markdown.lines(Vector(passages(answer)))
    case LibraryOperations.Citekeys           => Markdown.lines(citekeys(answer))
    case LibraryOperations.Aliases            => Markdown.lines(aliases(answer))
    case LibraryOperations.Neighbors          => Markdown.lines(Vector(neighbors(answer)))
    case LibraryOperations.ShowGraph          => Markdown.lines(Vector(graph(answer)))
    case LibraryOperations.ShowContradictions => Markdown.lines(Vector(contradictions(answer)))
    case LibraryOperations.ResolveEdges       => Markdown.lines(Vector(resolved(answer)))
    case LibraryOperations.RenameSource       => Markdown.lines(Vector(renamed(answer)))
    case LibraryOperations.DeleteSource       => Markdown.lines(Vector(deleted(answer)))
    case LibraryOperations.ImportSource       => Markdown.lines(imported(answer))
    case LibraryOperations.LintSource         => FormatMarkdown.report(answer)
    case LibraryOperations.FixSourceFormat    => FormatMarkdown.report(answer)

  private def deleted(done: Source.Deletion): String =
    val applied = done.applied == Source.Deletion.Applied(literal = true)
    val citekey = done.citekey.shown
    val refused = done.blockers.nonEmpty
    val head =
      if applied then s"# Deleted `$citekey`"
      else if refused then s"# Cannot delete `$citekey`"
      else s"# Would delete `$citekey` (dry run)"
    val blockers =
      if done.blockers.isEmpty then Vector.empty
      else
        Vector("", "**Refused — fix these first (there is no override):**", "") ++
          done.blockers.map(blocker =>
            s"- ${label(blocker.kind)}: `${blocker.id.shown}`${blocker.title.fold("")(title => s" — ${title.shown}")}"
          )
    val counts =
      if done.counts.isEmpty then
        Vector("", s"Nothing besides the record itself ${if applied then "removed" else "would go"}.")
      else
        Vector("", s"**${if applied then "Removed" else "Would remove"}** (with the record itself):", "") ++
          done.counts.map(count => s"- ${label(count.part)}: ${count.rows.shown}")
    val aliases =
      if done.aliases.isEmpty then Vector.empty
      else
        Vector(
          "",
          s"Old citekeys that stop resolving: ${done.aliases.map(alias => s"`${alias.shown}`").mkString(", ")}"
        )
    val edgesIn =
      if done.edgesIn.isEmpty then Vector.empty
      else
        Vector(
          "",
          s"Edges of other sources to it (${if applied then "parked" else "parked, not lost"}: they come back if it " +
            "is ingested again):",
          ""
        ) ++ done.edgesIn.map(edge => s"- `${edge.src.shown}` ${word(edge.kind)} → `${edge.dst.shown}`")
    val coverage =
      if done.coverage.isEmpty then Vector.empty
      else Vector("", s"Coverage reasons dropped from: ${done.coverage.map(slug => s"`${slug.shown}`").mkString(", ")}")
    val files =
      if done.files.isEmpty then Vector("", "Stored original: none on the server.")
      else
        Vector("", s"Stored original (${if applied then "removed" else "removed after the commit"}):", "") ++
          done.files.map(file => s"- `${file.shown}`")
    val failed =
      if done.filesFailed.isEmpty then Vector.empty
      else
        Vector("", "**Could not remove** (logged; remove by hand):", "") ++ done.filesFailed.map(file =>
          s"- ${file.shown}"
        )
    val mentions =
      if done.mentions.isEmpty then Vector.empty
      else
        Vector(
          "",
          s"Queue items that mention it (left as they are): ${done.mentions.map(item => s"#${item.shown}").mkString(", ")}"
        )
    val calibre = Vector(
      "",
      done.calibreId.fold("Calibre: no linked entry.")(id =>
        s"Calibre: the record links entry ${id.shown} (not checked against the library); it is NOT touched — " +
          "remove it in Calibre if it is there and should go too."
      )
    )
    val tail =
      if applied then
        Vector(
          "",
          s"Logged as item #${done.logEntry.fold("?")(_.shown)} of the log queue. A tombstone keeps a bundle merge " +
            s"from bringing it back. The exported mirror's `sources/$citekey.md` is not removed by " +
            "`histmersion export` — delete it there by hand."
        )
      else if refused then Vector.empty
      else Vector("", "_Dry run. Re-run with `--apply` to delete._")
    (Vector(head, "", s"**${done.title.shown}**") ++ blockers ++ counts ++ aliases ++ edgesIn ++ coverage ++ files ++
      failed ++ mentions ++ calibre ++ tail).mkString("\n")

  private def label(kind: Source.Deletion.Kind): String = kind match
    case Source.Deletion.Kind.Article          => "cited by article"
    case Source.Deletion.Kind.Event            => "primary source of event"
    case Source.Deletion.Kind.EventEdge        => "source of event relation"
    case Source.Deletion.Kind.EventParticipant => "source of event participant"
    case Source.Deletion.Kind.Job              => "still being written by job"

  private def label(part: Source.Deletion.Part): String = part match
    case Source.Deletion.Part.Findings        => "findings"
    case Source.Deletion.Part.FindingPlaces   => "gazetteer assignments of its findings"
    case Source.Deletion.Part.EdgesOut        => "edges from it"
    case Source.Deletion.Part.ParkedOut       => "parked edges from it (to works not in the corpus)"
    case Source.Deletion.Part.EdgesIn         => "edges from other sources to it — parked, not lost"
    case Source.Deletion.Part.Chunks          => "full-text chunks"
    case Source.Deletion.Part.Assets          => "figures"
    case Source.Deletion.Part.AssetLinks      => "links of its figures"
    case Source.Deletion.Part.AssetLinksTo    => "links of other figures to it or its findings"
    case Source.Deletion.Part.Attestations    => "attestations it makes"
    case Source.Deletion.Part.AttestationsOf  => "other sources' attestations of its findings, edges and datings"
    case Source.Deletion.Part.Assessments     => "assessment"
    case Source.Deletion.Part.Aliases         => "old citekeys"
    case Source.Deletion.Part.Identifiers     => "identifiers (DOI, file digest)"
    case Source.Deletion.Part.EventDatings    => "event datings it gives"
    case Source.Deletion.Part.GoalLinks       => "goal links to it"
    case Source.Deletion.Part.CoverageReasons => "articles' reasons for leaving it out"

  private def renamed(done: Source.Renamed): String =
    val counts = done.counts
    def listed(names: Vector[String]): String = if names.isEmpty then "none" else names.map(n => s"`$n`").mkString(", ")
    val columns =
      if counts.columns.isEmpty then " none"
      else counts.columns.map(column => s"\n  - ${column.table.shown}: ${column.rows.shown}").mkString
    val (from, to) = (done.oldCitekey.shown, done.newCitekey.shown)
    val calibre = done.calibreId.fold(
      s"Calibre: not pushed yet. `histmersion calibre push $to` looks for `<cli.calibre.originals-dir>/$to/paper.*` " +
        s"— rename the `$from` directory there first, or pass `--file`."
    )(id =>
      s"Calibre: book ${id.shown} is linked by its id, and Calibre never stores the citekey — nothing to change there."
    )
    Vector(
      s"# Renamed `$from` → `$to`",
      "",
      s"**${done.source.title.shown}**${done.source.year.fold("")(year => s" (${year.shown})")}",
      "",
      s"- findings renumbered: ${counts.findings.shown}",
      s"- articles rewritten (a version recorded for each): ${listed(counts.articles.map(_.shown))}",
      s"- source notes/summaries rewritten: ${listed(counts.sources.map(_.shown))}",
      s"- `[[links]]` rewritten: ${counts.links.shown}",
      s"- parked edges promoted: ${counts.edgesPromoted.shown}",
      s"- other columns:$columns",
      "",
      s"`$from` is now an alias: every read, URL and `[[$from]]` still resolves to `$to`.",
      "",
      calibre,
      "",
      s"Mirror: the next full `histmersion export` removes `sources/$from.md`."
    ).mkString("\n")

  private def source(shown: Source.Shown): String =
    val found = shown.source
    val meta = Vector(
      chips(found.authors.map(_.shown), "author"),
      found.year.fold("n.d.")(_.shown),
      found.venue.fold("")(_.shown),
      word(found.status)
    ).filter(_.nonEmpty).mkString(" · ")
    val period = Year.span(start = found.periodStart, end = found.periodEnd)
    val header = s"# ${found.title.shown}\n\n_$meta${if period.nonEmpty then s" · $period" else ""}_"
    val topics =
      if found.topics.isEmpty then "" else s"\n\n**Topics:** ${chips(found.topics.map(_.shown), "topic")}"
    val regions =
      if found.regions.isEmpty then "" else s"  \n**Regions:** ${chips(found.regions.map(_.shown), "place")}"
    val tags = if found.tags.isEmpty then "" else s"  \n**Tags:** ${chips(found.tags.map(_.shown), "tag")}"
    val doi = found.doi.fold("")(doi => s"  \n**DOI:** ${doi.shown}")
    val provenance =
      found.provenance.map(_.shown).filter(_.nonEmpty).fold("")(text => s"  \n**Provenance:** $text")
    val uid = s"  \n**Uid:** ${found.uid.shown}"
    val created = s"  \n_${found.creator.line(Some(found.createdAt.shown))}_"
    val summary = found.summary.fold("")(text => s"\n\n${text.shown.trim}")
    val notes = found.notes.map(_.shown.trim).filter(_.nonEmpty).fold("")(text => s"\n\n## Notes\n\n$text")
    val findings =
      if shown.findings.isEmpty then ""
      else s"\n\n## Findings (${shown.findings.size.toString})\n${shown.findings.map(finding).mkString("\n")}"
    header + topics + regions + tags + doi + provenance + uid + created + summary + notes + findings + FormatMarkdown
      .notice(shown.formatting)
      .shown

  private def finding(found: Finding): String =
    claimed(found, Vector(found.creator.line(found.createdAt.map(_.shown))))

  private def claimed(found: Finding, credit: Vector[String]): String =
    val where = place(found)
    val tail = (Vector(
      if where.nonEmpty then s"@ $where" else "",
      Year.span(start = found.periodStart, end = found.periodEnd),
      found.confidence.fold("")(confidence => s"(${word(confidence)})"),
      found.significance.fold("")(significance => s"[${word(significance)}]")
    ) ++ credit).filter(_.nonEmpty).mkString(" · ")
    s"- ${found.claim.shown}${if tail.nonEmpty then s"  \n  _${tail}_" else ""}"

  private def viewed(page: View): String = page match
    case View.Whole(shown, tail, mentions) => source(shown) + tailed(tail) + mentioned(mentions)
    case View.Summary(found)               =>
      val meta =
        Vector(chips(found.authors.map(_.shown), "author"), Year.span(start = found.periodStart, end = found.periodEnd))
          .filter(_.nonEmpty)
          .mkString(" · ")
      s"# ${found.title.shown}\n\n_${meta}_${found.summary.fold("")(text => s"\n\n${text.shown.trim}")}"
    case View.Findings(found) =>
      if found.isEmpty then "_(no findings)_"
      else s"## Findings (${found.size.toString})\n${found.map(claimed(_, Vector.empty)).mkString("\n")}"
    case View.Notes(notes) =>
      notes.map(_.shown.trim).filter(_.nonEmpty).fold("_(no notes)_")(text => s"## Notes\n\n$text")
    case View.Contents(entries) =>
      if entries.isEmpty then "_(no headings in body)_"
      else
        val items =
          entries.map(entry => s"- **${entry.heading.shown}** — ord ${entry.ord.shown}, ${entry.chars.shown} chars")
        s"### Table of Contents (${entries.size.toString} heading(s))\n\n${items.mkString("\n")}"
    case View.Excerpt(slice) => sliced(slice)

  private def tailed(tail: View.Tail): String = tail match
    case View.Tail.Bare             => ""
    case View.Tail.Scan(Some(text)) => s"\n\n---\n\n${text.shown}"
    case View.Tail.Scan(None)       => "\n\n_(no full text stored)_"
    case View.Tail.Sliced(slice)    => s"\n\n---\n\n${sliced(slice)}"

  private def sliced(slice: View.Slice): String =
    slice.more.fold(slice.text.shown)(more =>
      s"${slice.text.shown}\n\n_…${more.shown} more chars — pass offset=${slice.next.shown}_"
    )

  private def mentioned(mentions: Vector[View.Mention]): String =
    if mentions.isEmpty then ""
    else
      val items = mentions.map(mention =>
        s"- [${mention.title.fold(mention.slug.shown)(_.shown)}](/article/${mention.slug.shown})"
      )
      s"\n\n## Mentioned in articles (${mentions.size.toString})\n${items.mkString("\n")}"

  private def place(found: Finding): String = (found.lat, found.lon) match
    case (Some(lat), Some(lon)) => s"${found.regionName.fold("")(_.shown + " ")}(${lat.shown}, ${lon.shown})"
    case _                      => found.regionName.fold("")(_.shown)

  private def passages(found: Passages): String =
    val what =
      if found.regex == Passages.Regex(literal = true) then s"/${found.query.shown}/" else s"\"${found.query.shown}\""
    if found.passages.isEmpty then
      s"_No match for $what in `${found.citekey.shown}` (${found.bodyChars.shown} chars searched)._"
    else
      val counted =
        if found.capped == Passages.Capped(literal = true) then s"${found.matches.shown}+ matches (counting stopped)"
        else counting(count = found.matches.shown, one = "match", many = "matches")
      val head = s"## Passages: $what in `${found.citekey.shown}`\n\n" +
        s"_$counted in ${counting(count = found.total.shown, one = "passage", many = "passages")} · showing " +
        s"${found.passages.size.toString} · matches in **bold** · `get_source` with a passage's `offset` reads on " +
        "from it_"
      val items = found.passages.zipWithIndex.map { (hit, index) =>
        val where = hit.heading.fold("")(heading => s" · § ${heading.shown}")
        s"### ${(index + 1).toString} · offset ${hit.offset.shown}$where\n\n" +
          Passages.Units.marked(hit.text.shown, hit.matches)
      }
      val more = Passages.Count
        .beyond(found.total, found.passages)
        .map(more => s"_${more.shown} more — raise limit or narrow the query._")
      (Vector(head) ++ items ++ more.toVector).mkString("\n\n")

  private def citekeys(found: Vector[Citekey]): Vector[String] =
    if found.isEmpty then Vector("_No sources._") else found.map(citekey => s"- `${citekey.shown}`")

  private def aliases(found: Vector[Alias]): Vector[String] =
    if found.isEmpty then Vector("_No former citekeys._")
    else found.map(alias => s"- `${alias.alias.shown}` → `${alias.citekey.shown}`")

  private[library] def imported(done: Source.Imported): Vector[String] =
    Vector(
      s"imported ${done.imported.shown}, skipped ${done.skipped.size} (newer in DB), failed ${done.failed.size}, " +
        s"edges unified ${done.edgesResolved.shown}"
    ) ++ done.skipped.take(10).map(citekey => s"  ~ ${citekey.shown}") ++
      done.failed.take(10).map(failure => s"  ! ${failure.shown}")

  private def resolved(moved: Resolved): String =
    s"Resolved ${moved.resolved.shown} unresolved edge(s) to stored sources."

  private def neighbors(found: Vector[Neighbor]): String =
    if found.isEmpty then
      "_No references recorded._ An empty result is not evidence of agreement — disagreement edges are sparse."
    else
      def block(title: String, rows: Vector[Neighbor])(item: Neighbor => String): String =
        if rows.isEmpty then ""
        else s"\n\n**$title**\n${rows.map(row => s"- _${word(row.kind)}_ → ${item(row)}").mkString("\n")}"
      def sources(direction: Edge.Direction): Vector[Neighbor] =
        found.filter(row => row.target == Neighbor.Target.Source && row.direction == direction)
      val sourceItem: Neighbor => String = row =>
        val status = row.status.fold("")(status => s" _(${word(status)})_")
        val created = row.creator.fold("")(creator => s" · _${creator.line(row.createdAt.map(_.shown))}_")
        s"[[${row.citekey.shown}]]${row.title.fold("")(title => s" — ${title.shown}")}$status$created"
      "### Sources" +
        block("Outgoing (this → other)", sources(Edge.Direction.Out))(sourceItem) +
        block("Incoming (other → this)", sources(Edge.Direction.In))(sourceItem) +
        block("Articles", found.filter(_.target == Neighbor.Target.Article))(row =>
          s"[${row.title.fold(row.citekey.shown.replace("_", " "))(_.shown)}](/article/${row.citekey.shown})"
        ) +
        block("Not in the corpus yet", found.filter(_.target == Neighbor.Target.Unresolved))(row =>
          s"**${row.citekey.shown}**"
        )

  private def graph(found: Graph): String =
    if found.nodes.isEmpty then s"_No graph data for **${found.root.shown}**._"
    else
      val header = s"### Source graph · ${found.root.shown} (depth ${found.depth.shown}, " +
        s"${counting(count = found.nodes.size.toString, one = "node", many = "nodes")}, " +
        s"${counting(count = found.links.size.toString, one = "link", many = "links")})"
      val nodes = found.nodes
        .sortBy(node => (node.depth, node.id))
        .map { node =>
          val year = node.year.fold("")(year => s" (${year.shown})")
          val status = node.status.fold("")(status => s" _[${word(status)}]_")
          val depth = if node.depth == Graph.Depth(0) then " **root**" else s" d=${node.depth.shown}"
          s"- [[${node.id.shown}]]$year$status$depth${node.title.fold("")(title => s" — ${title.shown}")}"
        }
        .mkString("\n")
      val links = found.links
        .map(link => s"- `${link.source.shown}` →_${word(link.kind)}_ `${link.target.shown}`")
        .mkString("\n")
      s"$header\n\n**Nodes**\n$nodes\n\n**Links**\n$links"

  private def contradictions(found: Contradictions): String =
    if found.rows.isEmpty then
      "_No contradictions found._ An empty result is not evidence of agreement — disagreement edges are " +
        "extremely sparse in the corpus."
    else
      val items = found.rows.map { row =>
        val edge = (row.direction, row.kind, row.otherCitekey) match
          case (Some(direction), Some(kind), Some(other)) =>
            val arrow = if direction == Edge.Direction.Out then "→" else "←"
            val otherInfo = Vector(
              row.otherTitle.fold("")(_.shown),
              row.otherYear.fold("")(_.shown),
              row.otherStatus.fold("")(word)
            ).filter(_.nonEmpty).mkString(" · ")
            s"${word(kind)} $arrow **${other.shown}** ($otherInfo)"
          case _ => s"status: ${word(row.status)}"
        s"- **${row.citekey.shown}** (${row.year.fold("n.d.")(_.shown)} · ${word(row.status)}) — $edge"
      }
      s"### ${found.total.shown} contradiction(s)\n\n${items.mkString("\n")}\n\n" +
        "_Edge kinds: references, challenges, refutes, updates, superseded_by. " +
        "An empty result is not evidence of agreement._"

  private def chips(values: Vector[String], key: String): String =
    values
      .filter(_.nonEmpty)
      .map(value => s"[${value.replace("_", " ").replace("[", "\\[").replace("]", "\\]")}](/#$key=${encoded(value)})")
      .mkString(", ")

  private def encoded(value: String): String =
    value
      .getBytes(StandardCharsets.UTF_8)
      .map { byte =>
        val unsigned = byte & 0xff
        val char = unsigned.toChar
        if unsigned < 0x80 && (char.isLetterOrDigit || ".-*_".contains(char)) then char.toString
        else "%" + (if unsigned < 0x10 then "0" else "") + Integer.toHexString(unsigned).toUpperCase(Locale.ROOT)
      }
      .mkString

  private def counting(count: String, one: String, many: String): String =
    s"$count ${if count == "1" then one else many}"

  private def word[E](value: E)(using codec: JsonValueCodec[E]): String =
    writeToString(value).stripPrefix("\"").stripSuffix("\"")

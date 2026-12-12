package com.histmersion
package api.library.collections

import api.kernel.Markdown
import api.library.acquisition.IngestedMarkdown
import kernel.boundary.text.Show.shown

object CollectionMarkdown:
  def of[I, O](operation: CollectionsOperations[I, O], answer: O): Markdown = Markdown.lines(Vector(operation match
    case CollectionsOperations.Audit =>
      audit(answer)
    case CollectionsOperations.CalibreAudit   => audit(answer)
    case CollectionsOperations.CalibreReceive => imported(answer)
    case CollectionsOperations.UpdateAll      =>
      s"### ${answer.entries.size} Calibre update result(s)\n\n" + answer.entries
        .map(row => s"- `${row.id.shown}`: ${row.state.shown}")
        .mkString("\n")
    case CollectionsOperations.List   => answer.map(info).mkString("\n\n")
    case CollectionsOperations.Info   => info(answer)
    case CollectionsOperations.Search =>
      s"### ${answer.total.shown} collection entry(s)\n\n| id | title | year | authors |\n| --- | --- | --- | --- |\n" +
        answer.entries
          .map(entry =>
            s"| `${entry.id.shown}` | ${entry.title.shown} | ${entry.year.fold("—")(_.shown)} | ${entry.authors.map(_.shown).mkString(", ")} |"
          )
          .mkString("\n")
    case CollectionsOperations.Import => imported(answer)
    case CollectionsOperations.Link   =>
      s"Linked `${answer.citekey.shown}` to Calibre `${answer.id.shown}`: ${answer.title.shown}"
    case CollectionsOperations.Push =>
      s"Pushed `${answer.citekey.shown}` to Calibre `${answer.id.shown}`: ${answer.title.shown}"
    case CollectionsOperations.Update =>
      s"Updated Calibre `${answer.id.shown}` from `${answer.citekey.shown}`: ${answer.changed.map(_.shown).mkString(", ")}"
    case CollectionsOperations.SetFields =>
      s"Set ${answer.fields.map(_.shown).mkString(", ")} on Calibre `${answer.id.shown}`"
    case CollectionsOperations.Gaps        => gaps(answer)
    case CollectionsOperations.Sync        => gaps(answer.gaps) + s"\n\n${answer.pushes.size} push result(s)."
    case CollectionsOperations.CalibreGaps =>
      s"### ${answer.count.shown} source(s) not linked to Calibre\n\n" + answer.gaps
        .map(row => s"- `${row.citekey.shown}`: ${row.title.shown}")
        .mkString("\n")
    case CollectionsOperations.CalibreMeta =>
      s"### ${answer.title.shown}\n\n`${answer.citekey.shown}` — ${answer.authors.map(_.shown).mkString(", ")}"
    case CollectionsOperations.CalibrePushed =>
      s"Recorded Calibre `${answer.calibreId.shown}` for `${answer.citekey.shown}`"
    case CollectionsOperations.ArchiveSearch => archiveSearch(answer)
    case CollectionsOperations.ArchiveInfo   => archiveInfo(answer)
    case CollectionsOperations.ArchiveImport => IngestedMarkdown.of(answer).shown))

  private def info(found: Collection.Info): String =
    s"### ${found.title.shown} (`${found.name.shown}`)\n\n${found.description.shown}\n\n- can: ${found.capabilities.map(_.shown).mkString(", ")}\n- reachable: ${
        if found.reachable == Collection.Flag(literal = true) then "yes" else "no"
      }"

  private def audit(answer: Collection.Audit): String =
    s"### ${answer.checked.shown} Calibre entry(s) checked\n\n" + answer.findings
      .map(row => s"- `${row.id.shown}`: ${row.labels.map(_.shown).mkString(", ")}")
      .mkString("\n")

  private def imported(found: Collection.Imported): String =
    s"### Imported `${found.citekey.shown}`\n\n${found.title.shown}" + found.job.fold("")(job =>
      s"\n\nQueued OCR job `${job.shown}`"
    )

  private def gaps(found: Collection.Gaps): String =
    s"### ${found.count.shown} source(s) not in Calibre\n\n| citekey | title | year | authors | provenance | original |\n|---|---|---|---|---|---|\n" +
      found.gaps
        .filter(_.counted == Collection.Flag(literal = true))
        .map(row =>
          s"| `${row.citekey.shown}` | ${row.title.shown} | ${row.year.fold("—")(_.shown)} | ${row.authors.map(_.shown).mkString(", ")} | ${row.provenance.fold("")(_.shown)} | ${row.original.shown} |"
        )
        .mkString("\n")

  private def archiveSearch(found: Archive.Search): String =
    s"### ${found.count.shown} archive.org item(s) for “${found.query.shown}”\n\n| identifier | title | year | creator |\n| --- | --- | --- | --- |\n" +
      found.items
        .map(item =>
          s"| `${item.identifier.shown}` | ${item.title.fold("")(_.shown)} | ${item.year.fold("—")(_.shown)} | ${item.creator.map(_.shown).mkString(", ")} |"
        )
        .mkString("\n") +
      "\n\n_Check one with `histmersion archive info <id>` before importing._"

  private def archiveInfo(found: Archive.Item): String =
    val restriction = if found.lendingOnly == Collection.Flag(literal = true) then
      "\n\n> ⛔ **Lending-only item.** It must be BORROWED on archive.org; it is never downloaded here (no DRM circumvention)."
    else ""
    s"### ${found.title.fold("")(_.shown)}\n\n**Identifier:** `${found.identifier.shown}`  \n**Creator:** ${found.creator.map(_.shown).mkString(", ")}  \n**Year:** ${found.year.fold("—")(_.shown)}  \n**Publisher:** ${found.publisher.fold("—")(_.shown)}$restriction\n\n| file | format | MB |\n| --- | --- | --- |\n" +
      found.files
        .map(file => s"| ${file.name.shown} | ${file.format.fold("")(_.shown)} | ${file.megabytes.shown} |")
        .mkString("\n")

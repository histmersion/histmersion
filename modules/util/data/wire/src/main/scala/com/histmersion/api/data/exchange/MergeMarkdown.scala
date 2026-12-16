package com.histmersion
package api.data.exchange

import api.kernel.Markdown
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{writeToString, JsonValueCodec}

object MergeMarkdown:
  def imported(value: Merge.Imported): Markdown = Markdown.lines(
    Vector(
      "### Bundle import",
      "",
      s"- **bundle:** ${value.bundleId.shown}",
      s"- **dry run:** ${value.dryRun.shown}; **applied:** ${value.applied.shown}",
      s"- **blobs:** ${value.blobs.shown}; **merge:** ${value.mergeId.fold("none")(_.shown)}",
      ""
    ) ++
      value.counts.map(value => writeToString(value)) ++
      value.problems.map(_.text.shown) ++ value.conflicts.map(_.shown) ++ value.notes.map(_.shown) ++
      value.issues.map(_.title.shown)
  )

  def read(value: MergeHistory.View): Markdown = value match
    case MergeHistory.View.List(value)   => list(value.merges)
    case MergeHistory.View.Show(value)   => detail(value)
    case MergeHistory.View.Ledger(value) => ledger(value)

  def resolution(value: Merge.Resolution): Markdown = Markdown.lines(
    Vector("### Merge resolutions", "") ++
      value.bundle.map(id => s"- **bundle:** ${id.shown}") ++
      value.policy.editions.map(editions => s"- **editions:** ${word(editions)}") ++
      value.resolve.flatMap(answer =>
        Vector(s"- `${answer.issue.shown}`: ${answer.decision.shown}") ++
          answer.text.map(text => s"\n```text\n${text.shown}\n```")
      )
  )

  def session(value: Merge.Session): Markdown = Markdown.lines(
    Vector(
      "### Merge session",
      "",
      s"- **bundle:** ${value.bundle.shown}",
      s"- **revision:** ${value.updatedAt.fold("unsaved")(_.shown)}",
      "",
      resolution(value.resolutions).shown
    )
  )

  def plan(value: Merge.Plan): Markdown = Markdown.lines(
    Vector(
      "### Merge plan",
      "",
      s"- **bundle:** ${value.bundleId.shown}",
      s"- **from:** ${value.from.label.fold(value.from.id.shown)(_.shown)} → ${value.into.label.fold(value.into.id.shown)(_.shown)}",
      s"- **format:** ${value.formatVersion.shown}; **schema:** ${value.schemaVersion.shown}; **as of:** ${value.asOf.fold("unspecified")(_.shown)}",
      s"- **plan:** ${value.planHash.shown}",
      s"- **matches:** ${writeToString(value.matches)}",
      s"- **changes:** ${value.changes.shown}",
      s"- **resolved:** ${value.resolved.shown}",
      ""
    ) ++
      value.sources.flatMap(source =>
        Vector(
          s"- **${source.rightCitekey.shown}** `${source.rightUid.shown}` → ${source.leftCitekey.fold("new")(_.shown)} ${source.leftUid.fold("")(_.shown)}: ${word(source.outcome)} (${word(source.method)})",
          s"  - **score:** ${source.score.fold("not scored")(_.shown)}; **issue:** ${source.issue.fold("none")(_.shown)}"
        ) ++ source.why.map(reason => s"  - ${reason.shown}")
      ) ++
      value.issues.map(issue(_).shown) ++
      value.problems.map(problem => s"- **problem:** ${problem.text.shown}") ++
      value.resolutionErrors.map(problem => s"- **resolution:** ${problem.text.shown}") ++
      value.info.map(_.shown) ++ Vector("", "```yaml", value.template.shown, "```")
  )

  def issue(value: Merge.Issue): Markdown = Markdown.lines(
    Vector(
      "",
      s"#### ${value.id.shown}: ${value.title.shown}",
      s"- **kind:** ${word(value.kind)}; **entity:** ${word(value.entity)}; **severity:** ${word(value.severity)}",
      s"- **options:** ${value.options.map(word(_)).mkString(" | ")}",
      s"- **suggested:** ${value.suggested.fold("none")(_.shown)}; **decision:** ${value.decision.fold("open")(_.shown)}; **by:** ${value.decidedBy.fold("undecided")(word(_))}"
    ) ++
      value.condition.map(condition => s"- **conditional:** `${condition.issue.shown}` = ${word(condition.when)}") ++
      value.left.toVector.flatMap(side =>
        Vector(
          s"- **left:** ${side.label.shown} `${side.uid.shown}`",
          "```text",
          side.lines.map(_.shown).mkString("\n"),
          "```"
        )
      ) ++
      value.right.toVector.flatMap(side =>
        Vector(
          s"- **right:** ${side.label.shown} `${side.uid.shown}`",
          "```text",
          side.lines.map(_.shown).mkString("\n"),
          "```"
        )
      ) ++
      value.why.map(reason => s"- **why:** ${reason.shown}") ++
      value.detail.toVector.flatMap(detail => Vector("- **comparison:**", "```json", writeToString(detail), "```"))
  )

  def list(value: Vector[MergeHistory.Info]): Markdown = Markdown.lines(
    Vector("### Merges", "") ++ value.flatMap(info =>
      Vector(
        s"- `${info.id.shown}` — ${info.appliedAt.shown}, ${info.from.label.fold(info.from.id.shown)(_.shown)}, ${info.ledgerRows.shown} ledger rows, ${info.redirects.shown} redirects",
        s"  - **bundle:** ${info.bundleId.shown}; **sha256:** ${info.bundleSha256.shown}",
        s"  - **plan:** ${info.planHash.fold("import")(_.shown)}; **backup:** ${info.backup.fold("none")(_.shown)}"
      )
    )
  )

  def detail(value: MergeHistory.Detail): Markdown =
    val report = value.applied
      .map(report =>
        Vector(
          s"- **plan:** ${report.planHash.shown}; **applied:** ${report.applied.shown}",
          s"- **merge:** ${report.mergeId.fold("none")(_.shown)}; **backup:** ${report.backup.fold("none")(_.shown)}",
          s"- **tally:** ${writeToString(report.tally)}",
          s"- **log entry:** ${report.logEntry.fold("none")(_.shown)}; **replan changes:** ${report.replanChanges.fold("not recorded")(_.shown)}"
        ) ++
          report.reviews.toVector.flatten.map(review => s"- **review:** ${review.shown}") ++
          report.counts.map(counts) ++
          report.problems.map(problem =>
            s"- **problem:** ${problem.text.shown}\n```json\n${writeToString(problem)}\n```"
          ) ++
          report.issues.toVector.flatten.map(issue(_).shown) ++ report.notes.map(_.shown)
      )
      .orElse(
        value.imported.map(report =>
          Vector(
            s"- **blobs:** ${report.blobs.shown}; **dry run:** ${report.dryRun.shown}; **applied:** ${report.applied.shown}",
            s"- **merge:** ${report.mergeId.fold("none")(_.shown)}; **plan:** ${report.planHash.fold("none")(_.shown)}"
          ) ++
            report.counts.map(counts) ++ report.conflicts.map(conflict => s"- **conflict:** ${conflict.shown}") ++
            report.problems.map(problem =>
              s"- **problem:** ${problem.text.shown}\n```json\n${writeToString(problem)}\n```"
            ) ++
            report.issues.toVector.flatten.map(issue(_).shown) ++ report.notes.map(_.shown)
        )
      )
      .toVector
      .flatten
    Markdown.lines(
      Vector(list(Vector(value.merge)).shown, "") ++ report ++
        value.resolutions.map(resolution(_).shown) ++
        value.remembered.flatMap(answer =>
          Vector(s"- **remembered** `${answer.issue.shown}`: ${answer.decision.shown}") ++
            answer.text.map(text => s"\n```text\n${text.shown}\n```")
        )
    )

  def ledger(value: MergeHistory.Ledger): Markdown = Markdown.lines(
    Vector("### Merge ledger", "") ++ value.query.map(query => s"For `${query.shown}`") ++
      value.entries.map(entry =>
        s"- ${word(entry.kind)} `${entry.foreignUid.shown}` → `${entry.localUid.shown}` " +
          s"${entry.label.fold("")(_.shown)}: ${word(entry.decision)} (${entry.recordedAt.shown})\n" +
          s"  - **foreign revision:** ${entry.foreignRev.shown}; **local revision after:** ${entry.localRevAfter.fold("absent")(_.shown)}; **merge:** ${entry.mergeId.shown}"
      ) ++
      value.redirects.map(redirect =>
        s"- **redirect:** `${redirect.aliasUid.shown}` → `${redirect.uid.shown}` (${redirect.kind.shown}); **merge:** ${redirect.mergeId.fold("none")(_.shown)}"
      )
  )

  private def counts(value: MergeHistory.Counts): String =
    s"- ${word(value.kind)}: ${value.inserted.shown} inserted, ${value.updated.shown} updated, ${value.unchanged.shown} unchanged, ${value.keptLocal.shown} kept local, ${value.conflicts.shown} conflicts, ${value.deleted.shown} deleted, ${value.skippedDeleted.shown} skipped deleted, ${value.held.shown} held"

  private def word[A](value: A)(using JsonValueCodec[A]): String =
    writeToString(value).stripPrefix("\"").stripSuffix("\"")

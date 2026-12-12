package com.histmersion.api.library.acquisition

import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.boundary.text.Show.shown
import java.util.Locale

object DiscoveryMarkdown:
  def of[I, O](declared: DiscoveryOperations[I, O], answer: O): Markdown = declared match
    case DiscoveryOperations.Discover    => Markdown.lines(Vector(discovered(answer)))
    case DiscoveryOperations.Meta        => Markdown.lines(Vector(work(answer)))
    case DiscoveryOperations.Wikirefs    => Markdown.lines(Vector(wikirefs(answer)))
    case DiscoveryOperations.References  => Markdown.lines(Vector(cited(answer)))
    case DiscoveryOperations.Followups   => Markdown.lines(Vector(citing(answer)))
    case DiscoveryOperations.Assess      => Markdown.lines(Vector(assessed(answer)))
    case DiscoveryOperations.Retractions => Markdown.lines(Vector(mirror(answer)))
    case DiscoveryOperations.Refresh     => Markdown.lines(Vector(mirror(answer)))

  private def escaped(text: String): String = text.replace("|", "\\|").replace("\n", " ").trim
  private def counted(count: Option[Discovered.Count]): String = count.fold("—")(_.shown)
  private def year(written: Option[Year]): String = written.fold("—")(_.shown)
  private def linked(doi: Option[Discovered.Doi]): String =
    doi.fold("—")(found => s"[${found.shown}](https://doi.org/${found.shown})")
  private def table(header: Vector[String], rows: Vector[Vector[String]]): String =
    (Vector(header, header.map(_ => "---")) ++ rows).map(_.mkString("| ", " | ", " |")).mkString("\n")

  private def discovered(found: Discovered): String =
    if found.works.isEmpty then s"_No works found for **${escaped(found.query.shown)}**._"
    else
      val rows = found.works.map { work =>
        val notes = Vector(
          Option.when(work.isRetracted == Discovered.Retracted(literal = true))("⚠ retracted"),
          Option.when(work.inDb == Discovered.Held(literal = true))("in db"),
          Option.when(work.isOa == Discovered.Open(literal = true))(work.oaStatus.fold("oa")(_.shown))
        ).flatten.mkString(", ")
        val authors = work.authors.map(_.shown)
        Vector(
          work.citekey.fold("—")(citekey => escaped(citekey.shown)),
          escaped(work.title.fold("(untitled)")(_.shown)),
          year(work.year),
          escaped(authors.take(2).mkString(", ") + (if authors.size > 2 then " et al." else "")),
          counted(work.citedByCount),
          linked(work.doi),
          if notes.isEmpty then "—" else notes
        )
      }
      s"### ${found.count.shown} work(s) for “${escaped(found.query.shown)}”\n\n" +
        table(Vector("citekey", "title", "year", "authors", "cited", "doi", "notes"), rows) +
        "\n\n_Ingest one with `histmersion ingest <doi>`; `in db` means the corpus already has it._"

  private def work(found: Discovered.Work): String =
    val meta = Vector(
      found.authors.map(_.shown).mkString(", "),
      found.year.fold("")(_.shown),
      found.venue.fold("")(_.shown),
      found.workType.fold("")(_.shown)
    ).filter(_.nonEmpty).mkString(" · ")
    val access =
      if found.isOa == Discovered.Open(literal = true) then s"open access (${found.oaStatus.fold("?")(_.shown)})"
      else if found.oaStatus.isEmpty then "OA status unknown (the metadata came from Crossref, which records none)"
      else "no OA copy known"
    Vector(
      s"# ${found.title.fold("(untitled)")(_.shown)}",
      "",
      s"_${meta}_",
      "",
      s"**DOI:** ${linked(found.doi)}  ",
      s"**Citekey (proposed):** `${found.citekey.fold("—")(_.shown)}`  ",
      s"**Cited by:** ${counted(found.citedByCount)}  ",
      s"**Access:** $access" + found.oaUrl.fold("")(url => s" — ${url.shown}"),
      if found.isRetracted == Discovered.Retracted(literal = true) then "\n> ⚠ OpenAlex marks this work as RETRACTED."
      else "",
      if found.inDb == Discovered.Held(literal = true) then
        s"\n_Already in the corpus as `${found.citekey.fold("?")(_.shown)}`._"
      else "",
      found.abstractText.fold("")(text => s"\n## Abstract\n\n${text.shown}")
    ).filter(_.nonEmpty).mkString("\n")

  private def wikirefs(found: Discovered.Wikirefs): String =
    if found.dois.isEmpty && found.arxiv.isEmpty then s"_No DOIs cited by **${escaped(found.article.shown)}**._"
    else
      val known = found.known.toSet
      val rows = found.dois.map(doi => Vector(linked(Some(doi)), if known.contains(doi) then "in db" else "—"))
      s"### ${found.article.shown} — ${found.doiCount.shown} DOI(s), ${found.arxiv.size.toString} arXiv id(s)\n\n" +
        table(Vector("doi", "status"), rows) +
        (if found.arxiv.isEmpty then "" else s"\n\n**arXiv:** ${found.arxiv.map(_.shown).mkString(", ")}") +
        "\n\n_A trailhead, not a reading list: assess before ingesting (`histmersion assess <doi>`)._"

  private def cited(found: Cited): String =
    if found.references.isEmpty then
      s"_No reference list deposited for **${escaped(found.target.shown)}** (backend: ${found.backend.shown})._"
    else
      val rows = found.references.map(reference =>
        Vector(
          escaped(reference.title.orElse(reference.raw).fold("(unstructured)")(_.shown)).take(90),
          year(reference.year),
          linked(reference.doi),
          reference.citekey.fold("—")(citekey => s"`${citekey.shown}`")
        )
      )
      val edges =
        if found.edgesAdded != Discovered.Count(0) then s"${found.edgesAdded.shown} `references` edge(s) written"
        else "re-run with `--apply` to write the `references` edges"
      s"### ${found.count.shown} reference(s) of ${escaped(found.target.shown)} · backend ${found.backend.shown}\n\n" +
        table(Vector("reference", "year", "doi", "in corpus"), rows) +
        s"\n\n_${found.resolved.shown} of ${found.count.shown} resolve to stored sources; $edges._"

  private def citing(found: Citing): String =
    if found.followups.isEmpty then s"_Nothing cites **${escaped(found.target.shown)}** in that window._"
    else
      val influential = Citing.Influential(literal = true)
      val rows = found.followups.map(followup =>
        Vector(
          if followup.isInfluential == influential then "★" else "",
          escaped(followup.title.fold("(untitled)")(_.shown)).take(80),
          year(followup.year),
          followup.intents.map(_.shown).mkString(", "),
          s"**${followup.proposedKind.shown}**",
          linked(followup.doi),
          followup.citekey.fold("—")(citekey => s"`${citekey.shown}`")
        )
      )
      val contexts = found.followups.filter(_.contexts.nonEmpty).take(5).map { followup =>
        val weight = if followup.isInfluential == influential then "influential" else "background"
        s"- **${escaped(followup.title.fold("?")(_.shown))}** (${followup.proposedKind.shown} · $weight)\n" +
          followup.contexts.take(2).map(context => s"  > ${escaped(context.shown)}").mkString("\n")
      }
      val applied =
        if found.edgesAdded != Discovered.Count(0) then s"\n\n_${found.edgesAdded.shown} edge(s) added to the corpus._"
        else "\n\n_Re-run with `--apply` to record these as typed edges (only papers already in the corpus get one)._"
      val caveat = "\n\n_Proposed edge kinds are **proposed — verify by reading** the citing paper. " +
        "The classification is based on citation contexts and intents from Semantic Scholar, which " +
        "can be wrong (e.g. a paper that cites another to disagree may still be classified as `cites`)._"
      s"### ${found.count.shown} paper(s) citing ${escaped(found.target.shown)} · via ${found.backend.shown}\n\n" +
        table(Vector("★", "title", "year", "intents", "proposed edge", "doi", "in corpus"), rows) +
        (if contexts.isEmpty then "" else "\n\n**Citation contexts**\n" + contexts.mkString("\n")) +
        applied + caveat

  private def assessed(found: Assessed): String =
    val (icon, verdict, settles) = found.verdict match
      case Assessed.Verdict.Retracted  => ("⛔", "retracted", true)
      case Assessed.Verdict.Corrected  => ("⚠", "corrected", true)
      case Assessed.Verdict.Current    => ("✓", "current", true)
      case Assessed.Verdict.LowImpact  => ("·", "low-impact", false)
      case Assessed.Verdict.Unassessed => ("✓", "unassessed", false)
    val head = Vector(
      s"### $icon ${verdict.toUpperCase(Locale.ROOT)} — ${escaped(found.target.shown)}",
      "",
      s"**DOI:** ${linked(found.doi)}  ",
      found.citekey.fold("")(citekey => s"**Citekey:** `${citekey.shown}`  "),
      s"**Cited by:** ${counted(found.citedByCount)}" +
        found.influentialCitations.fold("")(count => s" (${count.shown} influential)") + "  ",
      s"**Recommendation:** ${found.recommendation.shown}"
    ).filter(_.nonEmpty).mkString("\n")
    val notices =
      if found.retractionWatch.isEmpty then ""
      else
        "\n\n**Retraction Watch**\n" + found.retractionWatch
          .map(notice =>
            s"- ${notice.nature.fold("notice")(_.shown)}${notice.date.fold("")(day => s" (${day.shown})")}" +
              notice.reason.fold("")(reason => s" — ${reason.shown}")
          )
          .mkString("\n")
    val updates =
      if found.crossrefUpdates.isEmpty then ""
      else
        "\n\n**Crossref update notices**\n" + found.crossrefUpdates
          .map(update =>
            s"- ${update.kind.fold("update")(_.shown)}: ${update.label.fold("")(_.shown)} ${linked(update.doi)}"
          )
          .mkString("\n")
    val applied = found.applied
      .map(status => s"\n\n_Stored `status` set to **${status.shown}**._")
      .orElse(
        found.kept.map(status =>
          s"\n\n_Kept **${status.shown}** (set by hand) — pass `--force-status` (`forceStatus: true`) to " +
            "overwrite it with this verdict._"
        )
      )
      .getOrElse(
        if settles && found.citekey.isDefined then
          "\n\n_Re-run with `--apply` to write this verdict to the source's `status`._"
        else ""
      )
    head + notices + updates + applied

  private def mirror(found: Assessed.Mirror): String =
    found.error match
      case Some(error) =>
        s"Retraction Watch refresh FAILED: ${error.shown} (the mirror still holds ${found.rows.shown} row(s))."
      case None if found.running == Assessed.Running(literal = true) =>
        s"Retraction Watch refresh running in the background; the mirror holds **${found.rows.shown}** row(s) " +
          "so far. Ask again to see whether it has finished."
      case None => s"Retraction Watch mirror: **${found.rows.shown}** row(s) from ${found.source.shown}."

package com.histmersion
package api.library.acquisition

import api.kernel.Markdown
import kernel.boundary.text.Show.shown

object IngestedMarkdown:
  def of(found: Ingested): Markdown = Markdown.lines(Vector(text(found)))

  private def text(found: Ingested): String =
    val heading =
      if found.created == Ingested.Created(literal = true) then s"### Ingested `${found.citekey.shown}`"
      else s"### Updated `${found.citekey.shown}`"
    val head = Vector(
      found.title.fold("")(title => s"${title.shown}  "),
      s"**DOI:** ${found.doi.fold("—")(doi => s"[${doi.shown}](https://doi.org/${doi.shown})")}  ",
      s"**PDF:** ${found.pdf.fold("none found through legal open access")(pdf =>
          s"${pdf.source.shown}, ${pdf.bytes.shown} bytes"
        )}  ",
      s"**Reference edges:** ${found.edgesAdded.shown}"
    ).filter(_.nonEmpty).mkString("\n")
    val steps = found.steps
      .map(step =>
        val mark = if step.ok == Ingested.Ok(literal = true) then "✓" else "✗"
        s"- $mark **${step.step.shown}** — ${step.detail.shown}"
      )
      .mkString("\n")
    val dropIn = found.dropIn.fold("")(text => s"\n\n> ${text.shown}")
    val assessed = found.assessment.fold("")(assessment => s"\n\n${DiscoveryMarkdown.assessed(assessment)}")
    s"$heading\n\n$head\n\n$steps$dropIn$assessed"

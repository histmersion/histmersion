package com.histmersion
package domain.library.workflows.enrich

import api.kernel.time.Year as WireYear
import api.library.Citekey as WireCitekey
import api.library.acquisition.Worklist as WireWorklist
import api.library.agents.EnrichWrites
import api.library.citations.Edge as WireEdge
import api.library.findings.Finding as WireFinding
import api.library.sources.{Patch as WirePatch, Source as WireSource}
import domain.automation.agents.Checkpoint
import domain.library.Citekey
import domain.library.acquisition.{Assessment, Discovery, DiscoveryControllers, Worklist}
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.sources.Patch
import kernel.Newtype

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

private[library] object Documents:
  def patch(value: Patch): Checkpoint.Output = Text.output(writeToString(wire(value)))
  def references(value: Discovery.Referenced): Checkpoint.Output =
    Text.output(writeToString(DiscoveryControllers.referenced(value)))
  def assessed(value: Assessment): Checkpoint.Output = Text.output(writeToString(DiscoveryControllers.assessed(value)))
  def fulfilled(item: Worklist.Id, citekey: Citekey): Checkpoint.Output = Text.output(
    writeToString(
      EnrichWrites.Fulfil(WireWorklist.Id.lift.carried(item), WireCitekey.lift.carried(citekey))
    )
  )

  private[enrich] def wire(value: Patch): WirePatch = WirePatch(
    metadata = Option.when(
      value.metadata.title.nonEmpty || value.metadata.authors.nonEmpty ||
        value.metadata.year.nonEmpty || value.metadata.venue.nonEmpty || value.metadata.doi.nonEmpty ||
        value.metadata.status.nonEmpty || value.metadata.provenance.nonEmpty || value.metadata.calibre.nonEmpty ||
        value.metadata.clear.nonEmpty
    )(
      value.metadata
        .into[WirePatch.Metadata]
        .withFieldComputed(_.title, _.title.map(title => Some(WireSource.Title.lift.carried(title))))
        .withFieldComputed(_.authors, _.authors.map(authors => Some(authors.map(WireSource.Author.lift.carried(_)))))
        .withFieldComputed(_.year, _.year.map(year => Some(WireYear.lift.carried(year))))
        .withFieldComputed(_.venue, _.venue.map(venue => Some(WireSource.Venue.lift.carried(venue))))
        .withFieldComputed(_.doi, _.doi.map(doi => Some(WireSource.Doi.lift.carried(doi))))
        .withFieldComputed(_.status, _.status.map(status => Some(status.transformInto[WireSource.Status])))
        .withFieldComputed(
          _.provenance,
          _.provenance.map(provenance => Some(WireSource.Provenance.lift.carried(provenance)))
        )
        .withFieldComputed(_.calibreId, _.calibre.map(id => Some(WireSource.CalibreId.lift.carried(id))))
        .withFieldComputed(
          _.clear,
          fields =>
            Option.when(fields.clear.nonEmpty)(
              fields.clear.toVector.sortBy(_.ordinal).map(field)
            )
        )
        .transform
    ),
    summary = value.summary.map(WireSource.Summary.lift.carried(_)),
    body = value.body.map(WireSource.Scan.lift.carried(_)),
    notes = value.notes.map(WireSource.Notes.lift.carried(_)),
    topics = value.topics.map(_.map(WireSource.Topic.lift.carried(_))),
    regions = value.regions.map(_.map(WireSource.Region.lift.carried(_))),
    period = value.period.map(_.transformInto[WirePatch.Span]),
    tags = value.tags.map(tags =>
      WirePatch.Tags(
        add = Option.when(tags.add.nonEmpty)(tags.add.map(WireSource.Tag.lift.carried(_))),
        remove = Option.when(tags.remove.nonEmpty)(tags.remove.map(WireSource.Tag.lift.carried(_))),
        replace = tags.replace.map(_.map(WireSource.Tag.lift.carried(_)))
      )
    ),
    findings = value.findings.map(findings =>
      WirePatch.Findings(
        add = Option.when(findings.add.nonEmpty)(findings.add.map(finding)),
        Option.when(findings.remove.nonEmpty)(findings.remove.map(WireFinding.Id.lift.carried(_))),
        replace = findings.replace.map(_.map(finding))
      )
    ),
    edges = value.edges.map(edges =>
      WirePatch.Edges(
        add = Option.when(edges.add.nonEmpty)(edges.add.map(edge)),
        remove = Option.when(edges.remove.nonEmpty)(edges.remove.map(edge))
      )
    ),
    ifUpdatedAt = value.expected.map(WireSource.At.lift.carried(_)),
    createdBy = None,
    via = None
  )

  private def edge(value: Edge.Input): WireEdge.Input = value
    .into[WireEdge.Input]
    .withFieldComputed(_.dst, edge => WireCitekey.lift.carried(edge.to))
    .withFieldComputed(_.src, _.from.map(WireCitekey.lift.carried(_)))
    .transform

  private def field(value: Patch.Field): WirePatch.Field = value match
    case Patch.Field.Year       => WirePatch.Field.Year
    case Patch.Field.Venue      => WirePatch.Field.Venue
    case Patch.Field.Doi        => WirePatch.Field.Doi
    case Patch.Field.Provenance => WirePatch.Field.Provenance
    case Patch.Field.Calibre    => WirePatch.Field.CalibreId

  private def finding(value: Finding.Input): WireFinding.Input = value
    .into[WireFinding.Input]
    .withFieldComputed(_.lat, _.point.map(point => WireFinding.Degrees.lift.carried(point.latitude)))
    .withFieldComputed(_.lon, _.point.map(point => WireFinding.Degrees.lift.carried(point.longitude)))
    .withFieldComputed(_.periodStart, _.period.map(period => WireYear.lift.carried(period.start)))
    .withFieldComputed(_.periodEnd, _.period.map(period => WireYear.lift.carried(period.end)))
    .withFieldComputed(
      _.tags,
      finding => Option.when(finding.tags.nonEmpty)(finding.tags.map(WireFinding.Tag.lift.carried(_)))
    )
    .transform

  private object Text extends Newtype[String, Pure]:
    private[Documents] def output(value: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(value))

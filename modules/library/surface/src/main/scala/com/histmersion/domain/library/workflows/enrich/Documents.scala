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

  private[enrich] def wire(value: Patch): WirePatch = value
    .into[WirePatch]
    .withFieldRenamed(_.metadata.calibre, _.metadata.matchingSome.calibreId)
    .withFieldComputedFrom(_.body)(_.body, _.map(WireSource.Scan.lift.carried(_)))
    .withFieldComputedFrom(_.period)(
      _.period,
      {
        case Patch.Edit.Kept             => None
        case Patch.Edit.Cleared          => Some(None)
        case Patch.Edit.Replaced(period) => Some(Some(period.transformInto[WirePatch.Span]))
      }
    )
    .forAll[Finding.Input, WireFinding.Input]
    .withFieldComputed(_.lat, _.point.map(point => WireFinding.Degrees.lift.carried(point.latitude)))
    .forAll[Finding.Input, WireFinding.Input]
    .withFieldComputed(_.lon, _.point.map(point => WireFinding.Degrees.lift.carried(point.longitude)))
    .forAll[Finding.Input, WireFinding.Input]
    .withFieldComputed(_.periodStart, _.period.map(_.start.transformInto[WireYear]))
    .forAll[Finding.Input, WireFinding.Input]
    .withFieldComputed(_.periodEnd, _.period.map(_.end.transformInto[WireYear]))
    .forAll[Edge.Input, WireEdge.Input]
    .withFieldComputed(_.dst, edge => WireCitekey.lift.carried(edge.to))
    .forAll[Edge.Input, WireEdge.Input]
    .withFieldComputed(_.src, _.from.map(WireCitekey.lift.carried(_)))
    .withFieldComputedFrom(_.expected)(_.ifUpdatedAt, _.map(WireSource.At.lift.carried(_)))
    .withFieldConst(_.createdBy, None)
    .withFieldConst(_.via, None)
    .transform

  private object Text extends Newtype[String, Pure]:
    private[Documents] def output(value: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(value))

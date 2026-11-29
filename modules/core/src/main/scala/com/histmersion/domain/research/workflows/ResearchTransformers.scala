package com.histmersion
package domain.research.workflows

import com.histmersion.util.json.JsonCodec
import com.histmersion.util.json.JsonCodec.given
import com.histmersion.domain.automation.agents.Checkpointed
import com.histmersion.domain.{KernelTransformers, Proposal}
import com.histmersion.domain.library.workflows.TwinTransformers
import com.histmersion.api.research.workflows as wire
import com.histmersion.api.research.{Coverage as WireCoverage, CritiquePair as WirePair, CritiqueReason as WireReason}
import com.histmersion.api.library.Citekey as WireCitekey
import com.histmersion.api.catalogue.Year as WireYear
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.research.{Coverage, CritiquePair, CritiqueReason}
import io.scalaland.chimney.Transformer

object ResearchTransformers extends ResearchRecords, TwinTransformers:
  override given ledger: Checkpointed[Ledger] = stored[Ledger, wire.ReviewLedger]
  override given amended: Checkpointed[Amended] = stored[Amended, wire.Amended]
  override given snapshot: Checkpointed[Snapshot] = stored[Snapshot, wire.Snapshot]
  override given finding: Checkpointed[Finding] = stored[Finding, wire.RaisedFinding]
  override given findings: Checkpointed[List[Finding]] = stored[List[Finding], List[wire.RaisedFinding]]
  override given merged: Checkpointed[Merged] = stored[Merged, wire.Merged]
  override given report: Checkpointed[Report] = stored[Report, wire.Report]
  override given recheck: Checkpointed[Recheck] = stored[Recheck, wire.RecheckedFindings]
  override given fix: Checkpointed[Fix] = stored[Fix, wire.Fix]
  override given extracted: Checkpointed[Extracted] = stored[Extracted, wire.Extracted]
  override given support: Checkpointed[Support] = stored[Support, wire.Support]
  override given proposal: Checkpointed[Proposal] = KernelTransformers.proposal

  val extractAnswer: JsonCodec[ExtractAnswer] = answer[ExtractAnswer, wire.ExtractionAnswer]
  val draftAnswer: JsonCodec[DraftAnswer] = answer[DraftAnswer, wire.WrittenDraft]
  val rulesAnswer: JsonCodec[RulesAnswer] = answer[RulesAnswer, wire.GuideReview]
  val coldReaderAnswer: JsonCodec[ColdReaderAnswer] = answer[ColdReaderAnswer, wire.ColdReaderAnswer]
  val skepticAnswer: JsonCodec[SkepticAnswer] = answer[SkepticAnswer, wire.SkepticAnswer]
  val recheckAnswer: JsonCodec[RecheckAnswer] = answer[RecheckAnswer, wire.RecheckAnswer]
  val fixerAnswer: JsonCodec[FixerAnswer] = answer[FixerAnswer, wire.FixerAnswer]

  given citekeyIn: Transformer[WireCitekey, Citekey] = storedCitekey
  given yearIn: Transformer[WireYear, Year] = storedYear
  given yearOut: Transformer[Year, WireYear] = wireYear
  given critiqueReasonIn: Transformer[WireReason, CritiqueReason] = Transformer.derive
  given critiqueReasonOut: Transformer[CritiqueReason, WireReason] = Transformer.derive
  given critiquePairOut: Transformer[CritiquePair, WirePair] = Transformer.derive
  given coverageEdgeIn: Transformer[WireCoverage.Edge, Coverage.Edge] = Transformer.derive

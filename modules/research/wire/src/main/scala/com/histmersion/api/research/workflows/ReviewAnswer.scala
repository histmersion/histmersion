package com.histmersion
package api.research.workflows

import api.research.articles.Draft
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.{description, encodedName}

object ReviewAnswer:
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Fixed = Fixed.T
  object Fixed extends Newtype[Boolean, Pure]

  @encodedName("EvidenceAnswer")
  final case class Evidence(
      @description("The source whose record shows it") citekey: Text,
      @description(
        "Where in that source's body the quote is (the get_source offset you read at); null if not from the body"
      ) offset: Option[Count],
      @description("The sentence of that record, copied EXACTLY from get_source") quote: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("FindingAnswer")
  final case class Finding(
      @description("major | minor — by the severity rules of your instructions") severity: Text,
      @description("The rule or kind your instructions name (e.g. synth, decorative, term, missing-critique)")
      kind: Text,
      @description("The section heading, or the first 8 words of the passage") where: Text,
      @description("The article's words the finding is about, copied exactly") quote: Text,
      @description("What is wrong, in one or two sentences") problem: Text,
      @description("What would fix it") fix: Text,
      @description(
        "The records the finding rests on (at most 3): citekey, offset, and the sentence copied exactly; empty only when it rests on the article's own text"
      ) evidence: Vector[Evidence],
      @description(
        "missing-critique only: the critique-checklist pair it is about, as src>dst (the critic first); null otherwise"
      ) pair: Option[Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ReaderFindingAnswer")
  final case class ReaderFinding(
      @description("major | minor — by the severity rules of your instructions") severity: Text,
      @description("The kind your instructions name (e.g. term, opaque, why, lost)") kind: Text,
      @description("The section heading, or the first 8 words of the passage") where: Text,
      @description("The article's words the finding is about, copied exactly") quote: Text,
      @description("What is wrong, in one or two sentences") problem: Text,
      @description("What would fix it") fix: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("CheckAnswer")
  final case class Check(
      @description("The ledger id of your earlier finding (R4, C2, S7…)") id: Text,
      @description("true when the current article no longer has the problem") fixed: Fixed,
      @description(
        "The current article's words that show it — the fixed text, or the problem still there — copied exactly; empty only when the passage was deleted"
      ) quote: Text,
      @description("One sentence: what changed, or why it is not fixed (needed when not fixed)") note: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("SpotCheckAnswer")
  final case class SpotCheck(
      @description("The cited source, read with get_source or passages in this step") citekey: Text,
      @description("The article's words, copied exactly") claim: Text,
      @description("attributable | extrapolatory | contradictory") verdict: Text,
      @description("The record's sentence it rests on, copied EXACTLY") recordQuote: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("NotMaterialAnswer")
  final case class NotMaterial(
      @description("The open pair, as src>dst") pair: Text,
      @description(
        "One sentence: what the article cites the source for, and why the critique does not touch it (quote the article's words)"
      ) reason: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ProposalAnswer")
  final case class Proposal(
      @description("status (change citekey's status) | edge (a disagreement edge from citekey to target)") kind: Text,
      @description("The source the change is about") citekey: Text,
      @description("status only: the status the record shows (current, contested, superseded, retracted…)")
      status: Option[Text],
      @description("edge only: challenges | refutes | updates | superseded_by") edgeKind: Option[Text],
      @description("edge only: the other source") target: Option[Text],
      @description("Why, in one sentence") evidence: Text,
      @description("The record's sentence that shows it, copied EXACTLY") quote: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("RulesAnswer")
  final case class Rules(
      @description("PASS | MINOR | MAJOR — the worst of your findings") verdict: Text,
      findings: Vector[Finding],
      @description("The filter you reconstructed and how many sources it returned") filter: Text,
      @description("Citekeys the filter returns that clearly belong and are neither cited nor under Not used")
      uncitedRelevant: Vector[Text],
      @description("Cited non-current, non-foundational citekeys whose status the article does not state")
      statusesSilent: Vector[Text],
      @description(
        "Checks 5–6: cited claims whose records you read in this step — at least three, on different sources (all when fewer are cited)"
      ) spotChecks: Vector[SpotCheck],
      @description(
        "One check per earlier finding of yours that the review ledger lists as open (empty when it lists none)"
      ) checks: Vector[Check]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ColdReaderAnswer")
  final case class ColdReader(
      @description("PASS | MINOR | MAJOR — the worst of your findings") verdict: Text,
      @description("Five plain sentences: the question, the answer, who disagrees with whom, what is open")
      explainBack: Text,
      @description(
        "The slot names (question, answer, disagreement, open) you could not fill from the text; [] when all four are filled"
      ) emptySlots: Vector[Text],
      findings: Vector[ReaderFinding],
      termsUndefined: Count,
      opaqueSentences: Count,
      @description("The section where you stopped following; null if you never did") lostAt: Option[Text],
      @description(
        "One check per earlier finding of yours that the review ledger lists as open (empty when it lists none)"
      ) checks: Vector[Check]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("SkepticAnswer")
  final case class Skeptic(
      @description("PASS | MINOR | MAJOR — the worst of your findings") verdict: Text,
      findings: Vector[Finding],
      @description(
        "Database errors you noticed, as changes for a person to approve: a status, or a disagreement edge — each with a quote from the record"
      ) proposals: Vector[Proposal],
      @description("How many load-bearing claims you checked") claimsChecked: Count,
      @description(
        "One check per earlier finding of yours that the review ledger lists as open (empty when it lists none)"
      ) checks: Vector[Check],
      @description(
        "Each open pair of the critique checklist that does NOT bear on a claim the article makes, with why (every open pair shown is either here or named by a missing-critique MAJOR finding)"
      ) notMaterial: Vector[NotMaterial]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("RecheckAnswer")
  final case class Recheck(
      @description("One check per finding you were asked to verify") checks: Vector[Check],
      @description(
        "New problems in the EDITED passages (a regression the fix made); outside them only a factual error, with evidence"
      ) findings: Vector[Finding],
      @description(
        "At most three short rules for the fixer, learned from a fix that did not fix or from a regression (each under 25 words)"
      ) lessons: Vector[Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("EditAnswer")
  final case class Edit(
      @description("replace | insertAfter | insertBefore | delete") op: Draft.Op,
      @description("Text copied EXACTLY from the current body, long enough to occur once") anchor: Text,
      @description("The new text (replace, insert_after, insert_before); null for delete") text: Option[Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("RejectionAnswer")
  final case class Rejection(
      @description("The id of the finding you reject (R2, S1…)") id: Text,
      @description("Why, in one sentence") reason: Text,
      @description("The source whose record contradicts the finding") citekey: Text,
      @description("The sentence of that record that contradicts it, copied EXACTLY (from get_source)") quote: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("SetAsideAnswer")
  final case class SetAside(
      @description(
        "The id of the missing-critique finding; empty for a checklist pair no finding names (one your edits brought in)"
      ) id: Text,
      @description("The pair, as src>dst — null to use the one the finding names") pair: Option[Text],
      @description(
        "One sentence, after reading both records: what the article cites the source for, and why the critique does not touch it"
      ) reason: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("WontFixAnswer")
  final case class WontFix(
      @description("The id of the finding you decline") id: Text,
      @description("Why, in one sentence") reason: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ReasonAnswer")
  final case class Reason(
      @description("A source the filter returns that the article leaves out") citekey: Text,
      @description("Why the article leaves it out; empty removes a stored reason") reason: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("FixerAnswer")
  final case class Fixer(
      @description(
        "The changes to the article, in order, each anchored on text copied EXACTLY from the body — small and local, never the whole article; code applies them"
      ) edits: Vector[Edit],
      @description("Ids of the findings you applied") applied: Vector[Text],
      @description("Findings you reject, each with the record's contradicting sentence") rejected: Vector[Rejection],
      @description("Claims you moved to the unresolved section") unresolvedMoved: Vector[Text],
      @description("What the next review round should know") notes: Text,
      @description(
        "Why the article leaves out a source its filter returns, one per source (the generated Not used list shows them); an empty reason removes one. Only for sources of the filter the article does not cite"
      ) reasons: Vector[Reason],
      @description("Findings you decline, with the reason: a MINOR, or a coverage MAJOR when no filter is recorded")
      wontFix: Vector[WontFix],
      @description(
        "missing-critique findings you answer by setting the critique aside as not material — the reason is stored with the article and closes the finding (instead of an edit); with no id, a checklist pair your edits brought in"
      ) setAside: Vector[SetAside]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

package com.histmersion
package util.data.exchange

import api.kernel.problem.Problem
import kernel.boundary.text.Show.shown

object MergeAnswers:
  def wire(problem: MergeApply.Refused): Problem =
    val (kind, text) = problem match
      case MergeApply.Refused.BundleChanged(_) =>
        (Problem.Case("BundleChanged"), Problem.Text("the kept bundle changed; upload it and plan again"))
      case MergeApply.Refused.PlanChanged(_, _) =>
        (Problem.Case("PlanChanged"), Problem.Text("the plan changed; read its current hash before applying"))
      case MergeApply.Refused.OpenQuestions =>
        (Problem.Case("OpenQuestions"), Problem.Text("resolve every blocking question before applying the merge"))
    Problem(Problem.Group("merge-apply"), kind, text)

  def wire(problem: MergeControllers.Refused): Problem = problem match
    case MergeControllers.Refused.InvalidDigest =>
      Problem(
        Problem.Group("merge"),
        Problem.Case("InvalidDigest"),
        Problem.Text("a bundle reference must be its sha256: 64 lowercase hexadecimal digits")
      )
    case MergeControllers.Refused.ImportChoice =>
      Problem(
        Problem.Group("merge"),
        Problem.Case("ImportChoice"),
        Problem.Text("give exactly one kept bundle hash or base64 archive")
      )
    case MergeControllers.Refused.ArchiveEncoding =>
      Problem(Problem.Group("merge"), Problem.Case("ArchiveEncoding"), Problem.Text("the archive must be valid base64"))
    case MergeControllers.Refused.NeedsApply(reason) =>
      Problem(Problem.Group("merge"), Problem.Case("NeedsApply"), Problem.Text.lift.carried(reason))
    case MergeControllers.Refused.OpenIssue(title) =>
      Problem(Problem.Group("merge"), Problem.Case("OpenIssue"), Problem.Text.lift.carried(title))

  def wire(problem: Session.Refused): Problem = problem match
    case Session.Refused.Concurrent(bundle) =>
      Problem(
        Problem.Group("merge-session"),
        Problem.Case("Concurrent"),
        Problem.Text.lift.carried(
          PlanQuestions.Text.read(
            s"the session for ${bundle.shown} changed; read it and retry with its current revision"
          )
        )
      )

  def wire(problem: History.Refused): Problem =
    val (kind, text) = problem match
      case History.Refused.BlankReference =>
        (Problem.Case("BlankReference"), Problem.Text("give a merge id or a record reference"))
      case History.Refused.InvalidLimit =>
        (Problem.Case("InvalidLimit"), Problem.Text("a history limit must be positive"))
      case History.Refused.InvalidId(_) =>
        (Problem.Case("InvalidId"), Problem.Text("a merge id prefix contains only hexadecimal digits and hyphens"))
      case History.Refused.Missing(_)   => (Problem.Case("Missing"), Problem.Text("no merge has that id prefix"))
      case History.Refused.Ambiguous(_) =>
        (Problem.Case("Ambiguous"), Problem.Text("that prefix names more than one merge; give more of its id"))
      case History.Refused.RecordMissing(_) =>
        (Problem.Case("RecordMissing"), Problem.Text("no record has that UID or source key"))
      case History.Refused.MissingDetail(_) =>
        (Problem.Case("MissingDetail"), Problem.Text("the merge's stored report is missing"))
      case History.Refused.InvalidState =>
        (Problem.Case("InvalidState"), Problem.Text("the merge history contains inconsistent identities"))
    Problem(Problem.Group("merge-history"), kind, text)

  def wire(problem: Resolution.Refused): Problem =
    val (kind, text) = problem match
      case Resolution.Refused.Flag(_) =>
        (Problem.Case("Flag"), Problem.Text("a resolution flag must be issue=decision"))
      case Resolution.Refused.BundleMismatch(_) =>
        (Problem.Case("BundleMismatch"), Problem.Text("the resolution file names another bundle"))
      case Resolution.Refused.Malformed(_) =>
        (Problem.Case("Malformed"), Problem.Text("the resolution file has a malformed field"))
      case Resolution.Refused.Unknown(_) =>
        (Problem.Case("Unknown"), Problem.Text("the resolution file names an unknown field"))
      case Resolution.Refused.MissingDecision(_) =>
        (Problem.Case("MissingDecision"), Problem.Text("replacement text needs a matching resolution decision"))
    Problem(Problem.Group("merge-resolution"), kind, text)

  def wire(problem: PlanQuestions.Refused): Problem =
    val (kind, text) = problem match
      case PlanQuestions.Refused.Stale(_) =>
        (Problem.Case("Stale"), Problem.Text("the resolution names an issue that is no longer in the plan"))
      case PlanQuestions.Refused.Alternative(_, _) =>
        (Problem.Case("Alternative"), Problem.Text("that decision is not offered for this issue"))
      case PlanQuestions.Refused.Conditional(_, _) =>
        (Problem.Case("Conditional"), Problem.Text("the issue's parent decision does not activate this resolution"))
      case PlanQuestions.Refused.Argument(_) =>
        (Problem.Case("Argument"), Problem.Text("that decision needs its argument after a colon"))
      case PlanQuestions.Refused.Unknown(_) =>
        (Problem.Case("Unknown"), Problem.Text("the resolution names an unknown decision"))
    Problem(Problem.Group("merge-plan"), kind, text)

  def wire(problem: MergeEncoding.Historical.Unexposed): Problem = Problem(
    Problem.Group("merge-history"),
    Problem.Case("UnexposedDiagnostic"),
    Problem.Text.lift.carried(
      PlanQuestions.Text.read(
        s"the historical diagnostic ${problem.group.shown}.${problem.kind.shown} has no typed public view; its stored data was retained"
      )
    )
  )

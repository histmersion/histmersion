package com.histmersion
package domain.automation.managers

import api.kernel.problem.Problem as WireProblem
import domain.automation.managers.hints.{HintBook, HintEffect, HintRecorder}
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

object ManagerAnswers:
  def manager(problem: ManagerService.Refused): WireProblem = problem match
    case ManagerService.Refused.Missing(id) => entry(problemCase = "Missing", text = s"no manager ${id.shown}")
    case ManagerService.Refused.Exists(id)  =>
      entry(problemCase = "Exists", text = s"the manager ${id.shown} exists already")
    case ManagerService.Refused.MissingItem(id) =>
      entry(problemCase = "MissingItem", text = s"no manager item ${id.shown}")
    case ManagerService.Refused.MissingHint(id) =>
      entry(problemCase = "MissingHint", text = s"no manager hint ${id.shown}")
    case ManagerService.Refused.MissingGoal(slug) =>
      entry(problemCase = "MissingGoal", text = s"no goal ${slug.shown}")
    case ManagerService.Refused.Raced(id, expected, found) =>
      entry(
        problemCase = "Raced",
        text = s"item ${id.shown} is ${found.wire.shown}, not ${expected.wire.shown}: it changed meanwhile"
      )
    case ManagerService.Refused.Moved(id, expected, found) =>
      entry(
        problemCase = "Moved",
        text = s"manager ${id.shown} is ${found.wire.shown}, not ${expected.wire.shown}: it changed meanwhile"
      )

  def settings(problem: Manager.Config.Refused): WireProblem = problem match
    case Manager.Config.Refused.Unreadable(spec) =>
      entry(problemCase = "Unreadable", text = s"'${spec.shown}' is not key=value (for example max-runs=2)")
    case Manager.Config.Refused.Unknown(key, known) =>
      entry(
        problemCase = "Unknown",
        text = s"no setting '${key.shown}'; the settings are ${known.map(_.shown).mkString(", ")}"
      )
    case Manager.Config.Refused.Invalid(key, spec) =>
      entry(problemCase = "Invalid", text = s"'${spec.shown}' is not a valid value for ${key.shown}")

  def cron(problem: Cron.Refused): WireProblem = problem match
    case Cron.Refused.Fields(text, macros) =>
      entry(
        problemCase = "Fields",
        text =
          s"'${text.shown}' needs five fields (minute hour day month weekday) or one of ${macros.map(_.shown).mkString(", ")}"
      )
    case Cron.Refused.Syntax(text) => entry(problemCase = "Syntax", text = s"'${text.shown}' is not a cron expression")
    case Cron.Refused.OutOfRange(text, field, token, low, high) =>
      entry(
        problemCase = "OutOfRange",
        text = s"'${token.shown}' in '${text.shown}' is outside ${field.toString} ${low.shown}–${high.shown}"
      )
    case Cron.Refused.Step(text, field, token) =>
      entry(problemCase = "Step", text = s"'${token.shown}' in '${text.shown}' is not a valid ${field.toString} step")
    case Cron.Refused.Backwards(text, field, token) =>
      entry(
        problemCase = "Backwards",
        text = s"'${token.shown}' in '${text.shown}' is a ${field.toString} range that runs backwards"
      )
    case Cron.Refused.NeverFires(text) => entry(problemCase = "NeverFires", text = s"'${text.shown}' never fires")
    case Cron.Refused.TooOften(text, gap, least) =>
      entry(
        problemCase = "TooOften",
        text =
          s"'${text.shown}' fires every ${gap.toMinutes.toString} minutes; the least gap is ${least.toMinutes.toString}"
      )

  def hint(problem: HintEffect.Refused): WireProblem = problem match
    case HintEffect.Refused.Action(action, allowed) =>
      entry(
        problemCase = "Action",
        text = s"'${action.shown}' is not one of ${allowed.map(_.action.shown).mkString(", ")}"
      )
    case HintEffect.Refused.ConfigByPerson =>
      entry(problemCase = "ConfigByPerson", text = "a person's hint cannot change settings: update the manager instead")
    case HintEffect.Refused.NoSettings =>
      entry(problemCase = "NoSettings", text = "a config action names at least one setting")
    case HintEffect.Refused.Settings(kind, keys) =>
      entry(
        problemCase = "Settings",
        text = s"a ${kind.shown} manager has no setting ${keys.map(_.shown).mkString(", ")}"
      )
    case HintEffect.Refused.NoTargets =>
      entry(
        problemCase = "NoTargets",
        text = "name the items it acts on: targets, a tag, a topic, a goal or the hint's item"
      )
    case HintEffect.Refused.NoUntil =>
      entry(problemCase = "NoUntil", text = "a hold needs a date (until) or a source (untilSource)")
    case HintEffect.Refused.Unreadable(until) =>
      entry(problemCase = "Unreadable", text = s"'${until.shown}' is not a date (2026-11-01) or an instant")
    case HintEffect.Refused.PriorityOutside(priority) =>
      entry(problemCase = "PriorityOutside", text = s"priority ${priority.shown} is outside -20 to 20")
    case HintEffect.Refused.Retired(id) => entry(problemCase = "Retired", text = s"hint ${id.shown} is retired")
    case HintEffect.Refused.Elsewhere(id, manager) =>
      entry(problemCase = "Elsewhere", text = s"hint ${id.shown} is not one of manager ${manager.shown}'s")

  def book(problem: HintBook.Refused): WireProblem = problem match
    case HintBook.Refused.Unknown(manager, kind) =>
      entry(
        problemCase = "UnknownKind",
        text = s"manager ${manager.shown} is of kind ${kind.shown}, which no part registers"
      )

  def recorder(problem: HintRecorder.Refused): WireProblem = problem match
    case HintRecorder.Refused.NoHint =>
      entry(problemCase = "NoHint", text = "a hint-effect run names its hint (params.hint)")

  def steering(problem: Steering.Refused): WireProblem = problem match
    case Steering.Refused.UnknownKind(kind) =>
      entry(problemCase = "UnknownKind", text = s"no manager kind ${kind.shown} is registered")
    case Steering.Refused.UnknownItem(item) =>
      entry(problemCase = "UnknownItem", text = s"no registered manager kind declares the item kind ${item.shown}")
    case Steering.Refused.Foreign(item, kind) =>
      entry(problemCase = "Foreign", text = s"the ${kind.shown} manager takes no ${item.shown} items")
    case Steering.Refused.NeedsGoal(kind) =>
      entry(problemCase = "NeedsGoal", text = s"a ${kind.shown} manager works for a goal: give its slug")
    case Steering.Refused.LibraryWide(kind) =>
      entry(problemCase = "LibraryWide", text = s"the ${kind.shown} manager is library-wide: it takes no goal")
    case Steering.Refused.Settings(kind, keys, known) =>
      entry(
        problemCase = "Settings",
        text = s"a ${kind.shown} manager has no setting ${keys.map(_.shown).mkString(", ")}; its settings are " +
          known.map(_.shown).mkString(", ")
      )
    case Steering.Refused.Elsewhere(item, manager) =>
      entry(problemCase = "Elsewhere", text = s"item ${item.shown} is not one of manager ${manager.shown}'s")
    case Steering.Refused.Until(until) =>
      entry(problemCase = "Until", text = s"'${until.shown}' is not a date (2026-11-01) or an instant")
    case Steering.Refused.NoRuns =>
      entry(problemCase = "NoRuns", text = "runs cannot be controlled: the agents' engine is not running")

  def controllers(problem: ManagerControllers.Refused): WireProblem = problem match
    case ManagerControllers.Refused.Status(word) =>
      entry(
        problemCase = "Status",
        text = s"no item status '${word.shown}': pending, held, active, done, stopped, failed or cancelled"
      )
    case ManagerControllers.Refused.Action(word) =>
      entry(
        problemCase = "Action",
        text = s"no item action '${word.shown}': hold, release, skip, reopen or priority (with a priority)"
      )
    case ManagerControllers.Refused.Sweep(word) =>
      entry(problemCase = "Sweep", text = s"no sweep '${word.shown}': acquisition or currency")
    case ManagerControllers.Refused.Suggested =>
      entry(problemCase = "Suggested", text = "a hint either carries its effect or asks for a suggestion, not both")
    case ManagerControllers.Refused.Exists(slug) =>
      entry(problemCase = "Exists", text = s"the goal ${slug.shown} exists already: an area is a new goal")

  private def entry(problemCase: String, text: String): WireProblem =
    WireProblem(WireProblem.Group("managers"), Text.problemCase(problemCase), Text.text(text))

  private object Text extends Newtype[String, Pure]:
    private[ManagerAnswers] def problemCase(raw: String): WireProblem.Case = WireProblem.Case.lift.carried(carry(raw))
    private[ManagerAnswers] def text(raw: String): WireProblem.Text = WireProblem.Text.lift.carried(carry(raw))

package com.histmersion
package domain.automation.autopilot

import domain.automation.approvals.ApprovalService
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum Ruling derives CanEqual:
  case Approve(why: Ruling.Approved)
  case Reject(why: Ruling.Rejected)
  case Leave(why: Ruling.Held)

  def decision: Option[ApprovalService.Decision] = this match
    case Approve(_) => Some(ApprovalService.Decision.Approve)
    case Reject(_)  => Some(ApprovalService.Decision.Reject)
    case Leave(_)   => None

  def note: Option[ApprovalService.Note] = this match
    case Approve(why) => Some(Ruling.Words.note(verb = "approved", why = Ruling.Words.approved(why)))
    case Reject(why)  => Some(Ruling.Words.note(verb = "rejected", why = Ruling.Words.rejected(why)))
    case Leave(_)     => None

object Ruling:
  type Slug = Slug.T
  object Slug extends Newtype[String, Pure]

  type Problem = Problem.T
  object Problem extends Newtype[String, Pure]

  type Count = AutopilotPolicy.Count

  enum Approved derives CanEqual:
    case Plan(articles: Count, least: Count, today: Count, cap: Count)
    case Publish(hits: Count, cited: Count, least: Count, today: Count, cap: Count)
    case GoalPlan(subGoals: Count, queries: Count, works: Count, depth: Count, deepest: Count, today: Count, cap: Count)

  enum Failed derives CanEqual:
    case SlugTaken(slug: Slug)
    case FewSources(slug: Slug, hits: Count, least: Count)

  enum Rejected derives CanEqual:
    case PlanEmpty
    case PlanChecks(failed: Vector[Failed])
    case NoFilter
    case DraftSources(hits: Option[Count], least: Count)
    case SelfCheck(problems: Vector[Problem])
    case NothingCited
    case DraftSlugTaken(slug: Slug)
    case ProposesNothing
    case TooDeep(subGoals: Count, depth: Count, deepest: Count)

  enum Held derives CanEqual:
    case OverCap(articles: Count, cap: Count)
    case CapReached(today: Count, cap: Count)
    case Gate(reason: AutoDecisions.Reason)
    case Unreadable
    case OpenSubGoals(open: Count, proposed: Count, most: Count)

  private[autopilot] object Words extends Newtype[String, Pure]:
    private[autopilot] def note(verb: String, why: String): ApprovalService.Note =
      ApprovalService.Note.lift.carried(carry(s"$prefix $verb — $why"))
    private[autopilot] def prefix: String = "autopilot:"
    private[autopilot] def approved(why: Approved): String = why match
      case Approved.Plan(articles, least, today, cap) =>
        s"${number(articles)} article(s), every slug free and every filter at least ${number(least)} sources; " +
          s"${number(today) + number(articles)} of ${number(cap)} today"
      case Approved.Publish(hits, cited, least, today, cap) =>
        s"filter ${number(hits)} sources (at least ${number(least)}), ${number(cited)} source(s) cited, " +
          s"no self-check problem; ${number(today) + 1} of ${number(cap)} today"
      case Approved.GoalPlan(subGoals, queries, works, depth, deepest, today, cap) =>
        s"${number(subGoals)} sub-goal(s), ${number(queries)} query(ies), ${number(works)} work(s) " +
          s"(depth ${number(depth)} of ${number(deepest)}); ${number(today) + 1} of ${number(cap)} today"
    private[autopilot] def rejected(why: Rejected): String = why match
      case Rejected.PlanEmpty                 => "the plan names no article"
      case Rejected.PlanChecks(failed)        => s"checks failed — ${failed.map(failure).mkString("; ")}"
      case Rejected.NoFilter                  => "the run records no coverage filter"
      case Rejected.DraftSources(hits, least) =>
        s"its filter returns ${hits.fold("an unknown number of")(found => number(found).toString)} source(s), " +
          s"fewer than ${number(least)}"
      case Rejected.SelfCheck(problems) =>
        s"the self-check left ${problems.size} problem(s): ${problems.take(3).map(text(_)).mkString("; ").take(600)}"
      case Rejected.NothingCited                      => "the text cites no source"
      case Rejected.DraftSlugTaken(slug)              => s"the slug ${text(slug)} is taken now"
      case Rejected.ProposesNothing                   => "the plan proposes nothing"
      case Rejected.TooDeep(subGoals, depth, deepest) =>
        s"it proposes ${number(subGoals)} sub-goal(s) for a goal ${number(depth)} level(s) below a root; " +
          s"sub-goals stop at depth ${number(deepest)}"
    private[autopilot] def held(why: Held): String = why match
      case Held.OverCap(articles, cap) =>
        s"the plan's ${number(articles)} article(s) exceed the day's cap of ${number(cap)} for its area"
      case Held.CapReached(today, cap)             => s"the day's cap is reached (${number(today)} of ${number(cap)})"
      case Held.Gate(reason)                       => gate(reason)
      case Held.Unreadable                         => "the approval carries nothing the checks can read"
      case Held.OpenSubGoals(open, proposed, most) =>
        s"the goal has ${number(open)} unfinished sub-goal(s) and the plan adds ${number(proposed)}; " +
          s"at most ${number(most)} are opened by code"
    private def gate(reason: AutoDecisions.Reason): String = reason match
      case AutoDecisions.Reason.Manual          => "its kind is decided by a person"
      case AutoDecisions.Reason.NoAuthority     => "the autopilot holds no authority to decide it"
      case AutoDecisions.Reason.Draining        => "the autopilot is draining"
      case AutoDecisions.Reason.CapReached(cap) =>
        s"the day's cap of ${AutoDecisions.Count.counted(cap).toString} is reached"
    private def failure(failed: Failed): String = failed match
      case Failed.SlugTaken(slug)               => s"${text(slug)}: the slug is taken now"
      case Failed.FewSources(slug, hits, least) =>
        s"${text(slug)}: its filter returns ${number(hits)} source(s), fewer than ${number(least)}"
    private def number(count: Count): Int = AutopilotPolicy.Count.number(count)
    private def text[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))

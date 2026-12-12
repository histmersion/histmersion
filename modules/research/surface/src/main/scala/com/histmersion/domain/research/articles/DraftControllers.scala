package com.histmersion
package domain.research.articles

import api.kernel.problem.Problem as WireProblem
import api.research.articles.{Article as WireArticle, Draft as WireDraft, Slug as WireSlug}
import domain.kernel.problem.Problems

final class DraftControllers(drafts: DraftService, wording: FormattingControllers.Wording):
  def check(asked: WireSlug, check: WireDraft.Asked.Check): Either[Problems, WireDraft.Checked] =
    for
      slug <- Slug.parsed(Slug.Asked.lift.carried(asked)).left.map(PutControllers.refused)
      draft <- Draft.of(
        check.edits.getOrElse(Vector.empty).map(DraftControllers.edit),
        check.body.map(Article.Body.lift.carried(_))
      )
      checked <- drafts.checked(slug, draft, check.kind.map(Article.Kind.Word.lift.carried(_)))
    yield wire(checked)

  def wire(checked: Draft.Checked): WireDraft.Checked =
    WireDraft.Checked(
      body = WireArticle.Body.lift.carried(checked.after),
      edits = checked.results.map(result),
      fatal = checked.fatal match
        case Draft.Fatal.Fatal       => WireDraft.Fatal(literal = true)
        case Draft.Fatal.Recoverable => WireDraft.Fatal(literal = false),
      kind = WireArticle.Kind.lift.carried(checked.kind),
      problems = checked.issues.map(problem),
      slug = WireSlug.lift.carried(checked.slug),
      wordsAfter = WireDraft.Words.lift.carried(Draft.Words.of(checked.after)),
      wordsBefore = WireDraft.Words.lift.carried(Draft.Words.of(checked.before))
    )

  private def result(done: Draft.Result): WireDraft.Result =
    WireDraft.Result(
      anchor = WireDraft.Anchor.lift.carried(done.head),
      index = WireDraft.Index.lift.carried(done.index),
      op = DraftControllers.op(done.edit.op),
      problem = done.issue.map(problem),
      text = done.edit.text.fold(WireDraft.Passage(""))(WireDraft.Passage.lift.carried(_))
    )

  private def problem(issue: Draft.Issue): WireProblem =
    WireDraft.problem(issue.places.map(DraftControllers.place), flaw(issue.flaw))

  private def flaw(found: Draft.Flaw): WireDraft.Flaw = found match
    case Draft.Flaw.Unanchored                => WireDraft.Flaw.Unanchored
    case Draft.Flaw.Ambiguous(anchor, places) =>
      WireDraft.Flaw.Ambiguous(WireDraft.Anchor.lift.carried(anchor), WireDraft.Count.lift.carried(places))
    case Draft.Flaw.Required(Draft.Field.Anchor) => WireDraft.Flaw.Required(WireDraft.Name("anchor"))
    case Draft.Flaw.Required(Draft.Field.Text)   => WireDraft.Flaw.Required(WireDraft.Name("text"))
    case Draft.Flaw.Textless                     => WireDraft.Flaw.Textless
    case Draft.Flaw.Escaped                      => WireDraft.Flaw.Escaped
    case Draft.Flaw.Dangling(target)             => WireDraft.Flaw.Dangling(WireDraft.Name.lift.carried(target))
    case Draft.Flaw.SourcesCited                 => WireDraft.Flaw.SourcesCited
    case Draft.Flaw.NotUsed                      => WireDraft.Flaw.NotUsed
    case Draft.Flaw.Method                       => WireDraft.Flaw.Method
    case Draft.Flaw.Uncited(opening)             => WireDraft.Flaw.Uncited(WireDraft.Name.lift.carried(opening))
    case Draft.Flaw.Filler(matches)              => WireDraft.Flaw.Filler(matches.map(WireDraft.Name.lift.carried(_)))
    case Draft.Flaw.Formatted(issue)             => WireDraft.Flaw.Formatted(wording.issue(issue))
    case Draft.Flaw.Empty                        => WireDraft.Flaw.Empty

object DraftControllers:
  def edit(asked: WireDraft.Asked.Edit): Draft.Edit =
    Draft.Edit(
      op = asked.op match
        case WireDraft.Op.Replace      => Draft.Op.Replace
        case WireDraft.Op.InsertAfter  => Draft.Op.InsertAfter
        case WireDraft.Op.InsertBefore => Draft.Op.InsertBefore
        case WireDraft.Op.Delete       => Draft.Op.Delete,
      anchor = Draft.Anchor.lift.carried(asked.anchor),
      text = asked.text.map(Draft.Passage.lift.carried(_))
    )

  def op(done: Draft.Op): WireDraft.Op = done match
    case Draft.Op.Replace      => WireDraft.Op.Replace
    case Draft.Op.InsertAfter  => WireDraft.Op.InsertAfter
    case Draft.Op.InsertBefore => WireDraft.Op.InsertBefore
    case Draft.Op.Delete       => WireDraft.Op.Delete

  def place(at: Draft.Place): WireDraft.Place = at match
    case Draft.Place.Anchor                    => WireDraft.Place.Anchor
    case Draft.Place.Text                      => WireDraft.Place.Text
    case Draft.Place.Formatting                => WireDraft.Place.Formatting
    case Draft.Place.Refused                   => WireDraft.Place.Refused
    case Draft.Place.Edited(index, done, head) =>
      WireDraft.Place.Edited(WireDraft.Index.lift.carried(index), op(done), WireDraft.Anchor.lift.carried(head))

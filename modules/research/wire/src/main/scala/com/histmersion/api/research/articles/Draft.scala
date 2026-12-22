package com.histmersion
package api.research.articles

import api.kernel.Markdown
import api.kernel.problem.Problem
import api.library.formatting.FormatIssue
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object Draft:
  type Anchor = Anchor.T
  object Anchor extends Newtype[String, Pure]

  type Passage = Passage.T
  object Passage extends Newtype[String, Pure]

  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Index = Index.T
  object Index extends Newtype[Int, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Words = Words.T
  object Words extends Newtype[Int, Pure]

  type Fatal = Fatal.T
  object Fatal extends Newtype[Boolean, Pure]

  enum Op(val word: Op.Word) derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("replace") case Replace extends Op(Op.Word("replace"))
    @named("insertAfter") case InsertAfter extends Op(Op.Word("insertAfter"))
    @named("insertBefore") case InsertBefore extends Op(Op.Word("insertBefore"))
    @named("delete") case Delete extends Op(Op.Word("delete"))

  object Op:
    type Word = Word.T
    object Word extends Newtype[String, Pure]

  final case class Result(anchor: Anchor, index: Index, op: Op, problem: Option[Problem], text: Passage)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Checked(
      body: Article.Body,
      edits: Vector[Result],
      fatal: Fatal,
      kind: Article.Kind,
      problems: Vector[Problem],
      slug: Slug,
      wordsAfter: Words,
      wordsBefore: Words
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Checked:
    def markdown(checked: Checked): Markdown =
      val edits =
        if checked.edits.isEmpty then ""
        else
          "\n\n### Edits\n\n" + checked.edits
            .map(result =>
              s"- edit ${result.index.shown} (${result.op.word.shown} \"${result.anchor.shown}\"): " +
                result.problem.fold("applies")(_.text.shown)
            )
            .mkString("\n")
      val count = checked.problems.size
      val counted = if count == 1 then "1 problem" else s"$count problems"
      val verdict =
        if checked.problems.isEmpty then
          "No problems: these are the checks code runs on the answer, and it would pass them."
        else if checked.fatal == Fatal(literal = true) then s"$counted, at least one FATAL (never written):"
        else s"$counted:"
      val problems =
        if checked.problems.isEmpty then ""
        else "\n\n" + checked.problems.map(found => s"- ${found.text.shown}").mkString("\n")
      Markdown.lines(
        Vector(
          s"## Check of [[${checked.slug.shown}]] (${checked.kind.shown})\n\n${checked.wordsBefore.shown} → " +
            s"${checked.wordsAfter.shown} words.$edits\n\n### Result\n\n$verdict$problems"
        )
      )

  enum Place derives CanEqual:
    case Anchor, Text, Formatting, Refused
    case Edited(index: Index, op: Op, head: Draft.Anchor)

  enum Flaw derives CanEqual:
    case Unanchored
    case Ambiguous(anchor: Anchor, places: Count)
    case Required(field: Name)
    case Textless
    case Escaped
    case Dangling(target: Name)
    case SourcesCited
    case NotUsed
    case Method
    case Uncited(opening: Name)
    case Filler(matches: Vector[Name])
    case Formatted(issue: FormatIssue)
    case Empty

  def problem(places: Vector[Place], flaw: Flaw): Problem =
    Problem(
      group = Problem.Group("draft"),
      `case` = Problem.Case.lift.carried(Sentence.named(flaw)),
      text = Problem.Text.lift.carried(Sentence.of(places, flaw))
    )

  type Sentence = Sentence.T
  object Sentence extends Newtype[String, Pure]:
    private def openingShown: Int = 80
    private def fillerShown: Int = 3

    def named(flaw: Flaw): Sentence = carry(flaw match
      case Flaw.Unanchored      => "Unanchored"
      case Flaw.Ambiguous(_, _) => "Ambiguous"
      case Flaw.Required(_)     => "Required"
      case Flaw.Textless        => "Textless"
      case Flaw.Escaped         => "Escaped"
      case Flaw.Dangling(_)     => "Dangling"
      case Flaw.SourcesCited    => "SourcesCited"
      case Flaw.NotUsed         => "NotUsed"
      case Flaw.Method          => "Method"
      case Flaw.Uncited(_)      => "Uncited"
      case Flaw.Filler(_)       => "Filler"
      case Flaw.Formatted(_)    => "Formatted"
      case Flaw.Empty           => "Empty")

    def of(places: Vector[Place], flaw: Flaw): Sentence =
      carry((places.map(place) :+ said(flaw)).mkString(": "))

    private def place(at: Place): String = at match
      case Place.Anchor                  => "anchor"
      case Place.Text                    => "text"
      case Place.Formatting              => "formatting"
      case Place.Refused                 => "its text is refused"
      case Place.Edited(index, op, head) => s"edit ${index.shown} (${op.word.shown} \"${head.shown}\")"

    private def said(flaw: Flaw): String = flaw match
      case Flaw.Unanchored =>
        "it is not in the article — copy it exactly from the current body (earlier edits included)"
      case Flaw.Ambiguous(anchor, places) =>
        s"the edit anchor '${anchor.shown}' matches ${places.shown} places — quote more of it so it matches one"
      case Flaw.Required(field)  => s"${field.shown} is required"
      case Flaw.Textless         => "a replace with no new text — give the text, or use delete to remove the passage"
      case Flaw.Escaped          => "escaped link brackets (\\[\\[…\\]\\]) link nothing"
      case Flaw.Dangling(target) => s"[[${target.shown}]] is neither a citekey nor an article"
      case Flaw.SourcesCited     => "a hand-written Sources cited section (the page generates it)"
      case Flaw.NotUsed          =>
        "a hand-written Not used section: the page generates it from the article's filter and its reasons"
      case Flaw.Method =>
        "a hand-written Method note: the page generates it (the filter, its counts, the statuses, the edges)"
      case Flaw.Uncited(opening) =>
        s"still a paragraph with no [[citekey]]: \"${opening.shown.take(openingShown)}\""
      case Flaw.Filler(matches) =>
        val more = if matches.size > fillerShown then s" (+${matches.size - fillerShown} more)" else ""
        s"banned filler — ${matches.take(fillerShown).map(_.shown).mkString(", ")}$more"
      case Flaw.Formatted(issue) =>
        val excerpt = issue.excerpt.shown
        s"${issue.rule.wire.shown} — ${issue.message.shown}" +
          (if excerpt.isEmpty then "" else s" · `${excerpt.replace("`", "'")}`")
      case Flaw.Empty => "the body is empty"

  object Asked:
    import kernel.boundary.json.WireConfig.Strict.given

    final case class Edit(op: Op, anchor: Anchor, text: Option[Passage])
        derives KindlingsJsonValueCodec,
          KindlingsSchema

    final case class Check(edits: Option[Vector[Edit]], body: Option[Article.Body], kind: Option[Article.Kind])
        derives KindlingsJsonValueCodec,
          KindlingsSchema

    final case class Text(text: Text.Content, field: Option[Text.Field], fix: Option[Text.Fix])
        derives KindlingsJsonValueCodec,
          KindlingsSchema

    object Text:
      type Content = Content.T
      object Content extends Newtype[String, Pure]

      enum Field derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
        @named("body") case Body
        @named("summary") case Summary
        @named("notes") case Notes

      type Fix = Fix.T
      object Fix extends Newtype[Boolean, Pure]

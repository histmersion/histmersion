package com.histmersion
package domain.library.formatting

import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import domain.library.sources.Source
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

object Format:
  enum Rule derives CanEqual:
    case Frontmatter, WrappedInFence, UnclosedFence, IndentedCode, LiteralEscape, AgentChatter, Placeholder,
      TableNotRendered, TableColumns, Emphasis, CodeSpan, Strikethrough, Math, HtmlEntity, HtmlTag, LinkSyntax,
      LinkEmpty, BareUrl, WikiPathLink, Wikilink, WikilinkUnresolved, BareCitekey, Image, Footnote,
      HeadingSyntax, SetextHeading, HeadingLevel, DuplicateHeading, SourcesCitedSection, ListGlued, ListMarkers

    def severity: Severity = this match
      case AgentChatter | Placeholder | TableColumns | Strikethrough | Math | HtmlTag | BareUrl | WikiPathLink |
          WikilinkUnresolved | BareCitekey | HeadingLevel | DuplicateHeading | SourcesCitedSection | ListMarkers =>
        Severity.Warning
      case Frontmatter | WrappedInFence | UnclosedFence | IndentedCode | LiteralEscape | TableNotRendered | Emphasis |
          CodeSpan | HtmlEntity | LinkSyntax | LinkEmpty | Wikilink | Image | Footnote | HeadingSyntax | SetextHeading |
          ListGlued =>
        Severity.Error

  enum Severity derives CanEqual:
    case Error, Warning

  enum Field derives CanEqual:
    case Body, Summary, Notes

  enum Purpose derives CanEqual:
    case Article, Source

  enum Kind derives CanEqual:
    case Document, Fence, Indented, Code, Text, Emphasis, Strong, Link, Reference, Image, Html, Heading,
      Paragraph, Table, Bullets, Ordered, Item, Other

  enum Form derives CanEqual:
    case Plain, Setext, Defined

  final case class Node(
      kind: Kind,
      start: Number,
      end: Number,
      parent: Option[Number],
      ancestors: Set[Kind],
      next: Option[Number],
      text: Text,
      textStart: Number,
      marker: Text,
      closing: Text,
      url: Text,
      level: Number,
      form: Form
  ) derives CanEqual

  trait Parser:
    def nodes(text: Text): Vector[Node]

  final case class Context(purpose: Purpose, resolved: Option[Set[Text]], citekeys: Option[Set[Text]])

  object Context:
    def source: Context = Context(purpose = Purpose.Source, resolved = None, citekeys = None)
    def article: Context = Context(purpose = Purpose.Article, resolved = None, citekeys = None)

  type Number = Number.T
  object Number extends Newtype[Int, Pure]:
    private[formatting] def of(value: Int): Number = carry(value)
    extension (number: Number) private[formatting] def value: Int = unwrap(number)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[formatting] def of(value: String): Text = carry(value)
    extension (text: Text) private[formatting] def value: String = unwrap(text)

    def lookups(texts: Vector[Text]): Set[Text] = Inspection.lookups(texts)

    def checked(text: Text, field: Field, parser: Parser, context: Context): Vector[Issue] =
      Inspection.checked(text, field, parser, context)

    def fixed(text: Text, field: Field, parser: Parser, context: Context): Fixed =
      Inspection.fixed(text, field, parser, context)

  final case class Refused(errors: NonEmptyVector[Issue]) extends KernelProblem:
    def outcome: Outcome = Outcome.Usage

  enum Closing derives CanEqual:
    case Missing, Shorter

  enum TagFault derives CanEqual:
    case Unknown, Unopened, UnclosedInline, UnclosedBlock

  enum WikiFault derives CanEqual:
    case Embed, Empty, Path, Invalid, Escaped, Padded, MissingLeft, MissingRight

  enum Detail derives CanEqual:
    case Frontmatter(keys: Vector[Text])
    case Metadata(count: Number, key: Text)
    case Wrapped
    case Fence(marker: Text, closing: Closing)
    case Indented
    case Escape(letter: Text)
    case Chatter
    case Placeholder(token: Text)
    case TableDelimiter(rows: Number)
    case TableWidth(header: Number, delimiter: Number)
    case TableGlued
    case TableUnparsed
    case TableCells(actual: Number, expected: Number)
    case TableContinuation
    case EmphasisSpace(marker: Text)
    case EmphasisOdd(marker: Text)
    case EmphasisUnpaired(marker: Text)
    case StrayStar
    case Underscore
    case Starred
    case Backtick
    case CurlyBacktick
    case Struck
    case MathDollars(count: Number)
    case MathParentheses
    case Entity(token: Text, entity: Text)
    case Tag(name: Text, fault: TagFault)
    case LinkSpace
    case LinkUnclosed
    case AutolinkUnclosed
    case LinkInvisible
    case LinkTargetMissing
    case Url
    case WikiPath(url: Text, wiki: Text)
    case Wiki(raw: Text, target: Text, fault: WikiFault)
    case Unresolved(target: Text)
    case Bare(names: Vector[Text])
    case ImageEmpty
    case ImageLocal(path: Text)
    case Footnote(label: Text, form: FootnoteForm, pairing: Pairing)
    case HeadingSpace(marker: Text, first: Text)
    case HeadingTrailing
    case Setext(underline: Text, title: Text)
    case EmptyHeading
    case NestedHeading
    case SecondTitle(purpose: Purpose)
    case SkippedLevel(before: Number, after: Number)
    case RepeatedHeading(level: Number, title: Text, first: Number)
    case SourcesCited
    case GluedList(form: ListForm)
    case BulletChange(before: Text, after: Text)
    case Numbering(written: Vector[Number], expected: Vector[Number])

  enum FootnoteForm derives CanEqual:
    case Definition, Marker

  enum Pairing derives CanEqual:
    case Paired, Missing

  enum ListForm derives CanEqual:
    case Bullets, Numbers

  enum Repair derives CanEqual:
    case Frontmatter, Metadata, Wrapper, Indentation, TableBlank, ListBlank, RuleBlank, EmphasisSpace, LinkSpace,
      Autolink, Url, HeadingTrailing, Unescape
    case Escape(letter: Text)
    case Write(text: Text)
    case HeadingSpace(marker: Text)

  final case class Edit(start: Number, end: Number, replacement: Text) derives CanEqual

  final case class Issue(
      rule: Rule,
      severity: Severity,
      field: Field,
      line: Number,
      column: Number,
      excerpt: Text,
      detail: Detail,
      edits: Vector[Edit],
      repair: Option[Repair]
  ) derives CanEqual

  final case class Applied(rule: Rule, line: Number, repair: Repair) derives CanEqual

  final case class Fixed(text: Text, applied: Vector[Applied]) derives CanEqual

  def source(source: Source, parser: Parser, context: Context): Vector[Issue] =
    source.summary.toVector.flatMap(summary =>
      Text.checked(Text.lift.carried(summary), Field.Summary, parser, context)
    ) ++
      source.notes.toVector.flatMap(notes => Text.checked(Text.lift.carried(notes), Field.Notes, parser, context))

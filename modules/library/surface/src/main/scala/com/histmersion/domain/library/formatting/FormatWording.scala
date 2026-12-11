package com.histmersion
package domain.library.formatting

import api.library.formatting.{FormatIssue, FormatReport, FormatRule}
import domain.library.formatting.Format.*
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

object FormatWording:
  type Line = Line.T
  object Line extends Newtype[String, Pure]:
    private[library] def of(text: String): Line = carry(text)

  def wire(issue: Issue): FormatIssue =
    FormatIssue(
      rule = wire(issue.rule),
      severity = issue.severity match
        case Severity.Error   => FormatIssue.Severity.Error
        case Severity.Warning => FormatIssue.Severity.Warning,
      field = issue.field match
        case Field.Body    => FormatIssue.Field.Body
        case Field.Summary => FormatIssue.Field.Summary
        case Field.Notes   => FormatIssue.Field.Notes,
      line = FormatIssue.Line.lift.carried(issue.line),
      column = FormatIssue.Column.lift.carried(issue.column),
      excerpt = FormatIssue.Excerpt.lift.carried(issue.excerpt),
      message = FormatIssue.Message.lift.carried(Line.of(message(issue.detail))),
      fix = issue.repair.map(repair => FormatIssue.Fix.lift.carried(Line.of(repaired(repair))))
    )

  def refused(problem: Refused): Line =
    val errors = problem.errors.toVector
    val count = errors.size
    val plural = if count == 1 then "formatting error" else "formatting errors"
    val more = if count > 5 then s"; … and ${count - 5} more" else ""
    Line.of(s"refused (strict): $count $plural — ${errors.take(5).map(issue => line(issue).shown).mkString("; ")}$more")

  def line(issue: Issue): Line =
    val field = issue.field match
      case Field.Body    => "body"
      case Field.Summary => "summary"
      case Field.Notes   => "notes"
    val severity = issue.severity match
      case Severity.Error   => "error"
      case Severity.Warning => "warning"
    val excerpt = if issue.excerpt.shown.isEmpty then "" else s" · `${issue.excerpt.shown.replace('`', '\'')}`"
    val fix = issue.repair.fold("")(repair => s" · fix: ${repaired(repair)}")
    Line.of(
      s"$field L${issue.line.shown}:${issue.column.shown} $severity ${word(issue.rule)} — ${message(issue.detail)}$excerpt$fix"
    )

  def applied(done: Applied): Line =
    Line.of(s"${word(done.rule)} at line ${done.line.shown}: ${repaired(done.repair)}")

  def fixed(field: Field, done: Applied): FormatReport.Fixed =
    val name = field match
      case Field.Summary => "summary"
      case Field.Notes   => "notes"
      case Field.Body    => "body"
    FormatReport.Fixed.lift.carried(Line.of(s"$name: ${applied(done).shown}"))

  private def escapeName(letter: Text): String = letter.shown match
    case "n" => "newline"
    case "t" => "tab"
    case _   => "carriage return"

  private def repaired(repair: Repair): String = repair match
    case Repair.Frontmatter          => "remove the frontmatter block (its keys are the record's own fields)"
    case Repair.Metadata             => "remove the metadata lines (they are the record's own fields)"
    case Repair.Wrapper              => "remove the wrapping fence lines"
    case Repair.Indentation          => "remove the indentation"
    case Repair.TableBlank           => "insert a blank line before the table"
    case Repair.ListBlank            => "insert a blank line before the list"
    case Repair.RuleBlank            => "insert a blank line before the rule"
    case Repair.EmphasisSpace        => "remove the spaces inside the markers"
    case Repair.LinkSpace            => "remove the space between ] and ("
    case Repair.Autolink             => "close it with >"
    case Repair.Unescape             => "remove the backslashes"
    case Repair.Url                  => "wrap it in <…>"
    case Repair.HeadingTrailing      => "remove the trailing #"
    case Repair.Escape(letter)       => s"replace `\\${letter.shown}` with a real ${escapeName(letter)}"
    case Repair.Write(text)          => s"write ${text.shown}"
    case Repair.HeadingSpace(marker) => s"insert a space after `${marker.shown}`"

  private def message(detail: Detail): String = detail match
    case Detail.Frontmatter(keys) =>
      val names = keys.take(4).map(_.shown).mkString(", ") + (if keys.size > 4 then ", …" else "")
      s"a YAML frontmatter block ($names) pasted into the text: the page shows a rule and the keys as a heading — the record's fields hold this metadata"
    case Detail.Metadata(count, key) =>
      s"${count.shown} metadata lines (`${key.shown}: …`) pasted at the top: they show as a paragraph of text"
    case Detail.Wrapped =>
      "the whole text is inside a code fence, so the page shows it as one grey block of raw Markdown"
    case Detail.Fence(marker, closing) =>
      val why = closing match
        case Closing.Missing => s"`${marker.shown}` is never closed"
        case Closing.Shorter =>
          s"its closing fence is shorter than the opening `${marker.shown}`, so it does not close it"
      s"a code fence: $why — everything to the end of the text renders as code"
    case Detail.Indented =>
      "text indented by four or more spaces after a blank line renders as a grey code block, not prose"
    case Detail.Escape(letter) =>
      s"a literal `\\${letter.shown}` (an escaped ${escapeName(letter)} from JSON) — it shows as backslash-${letter.shown}"
    case Detail.Chatter            => "a line addressed to whoever asked for the text, not part of it — delete it"
    case Detail.Placeholder(token) =>
      s"placeholder `${token.shown}` left in the text — fill it or move the gap to an *Unresolved* / *Open questions* section"
    case Detail.TableDelimiter(rows) =>
      s"${rows.shown} rows of pipes with no `|---|` delimiter row under the first one — the renderer shows them as text; add a delimiter row with one `---` per column"
    case Detail.TableWidth(header, delimiter) =>
      s"the header has ${header.shown} cells but the delimiter row has ${delimiter.shown} — the renderer shows the table as text; give the delimiter row one `---` per header cell"
    case Detail.TableGlued =>
      "no blank line between the paragraph above and the table — the renderer folds the table into the paragraph as text"
    case Detail.TableUnparsed                => "these rows of pipes do not parse as a table — they show as text"
    case Detail.TableCells(actual, expected) =>
      val what = if actual.value > expected.value then
        s"has ${actual.shown} cells, the header ${expected.shown} — the extra ones are dropped (an unescaped `|` inside a cell? write `\\|`)"
      else s"has ${actual.shown} cells, the header ${expected.shown} — the missing ones render blank"
      s"this table row $what"
    case Detail.TableContinuation =>
      "the table row above is split across lines: this continuation renders as a paragraph under the table, and the row is short of cells"
    case Detail.EmphasisSpace(marker) =>
      s"`${marker.shown}` with a space just inside it does not make bold/italic text — it shows literally"
    case Detail.EmphasisOdd(marker) =>
      s"this line has an odd number of `${marker.shown}` — the markers show literally instead of bold"
    case Detail.EmphasisUnpaired(marker) =>
      s"`${marker.shown}` cannot pair here (next to punctuation or space on the wrong side) — the markers show literally instead of bold"
    case Detail.StrayStar =>
      "a stray `*` next to bold/italic text: the asterisks do not balance (`***a**`, or a starred form inside bold), so one shows outside the bold — for a bold starred form write `**\\*a**`"
    case Detail.Underscore => "an `_` that opens or closes italics but has no partner — it shows literally"
    case Detail.Starred    =>
      "asterisks meant literally (a starred form like *deiwos) pair up into italics here, so the text in between turns italic and the asterisks vanish — write them as `\\*`"
    case Detail.Backtick      => "an unpaired backtick — it shows literally and the code span never starts"
    case Detail.CurlyBacktick =>
      "a code span opened with ` but closed with a curly quote — the backtick shows literally"
    case Detail.Struck             => "`~~…~~` — the renderer has no strikethrough, so the tildes show around the text"
    case Detail.MathDollars(count) =>
      if count.value % 2 == 1 then
        s"${count.shown} `$$$$` math delimiter(s) — an odd number, and the renderer does not typeset math anyway"
      else "`$$…$$` math — the renderer does not typeset it; the TeX shows raw"
    case Detail.MathParentheses =>
      "`\\(…\\)` math — the renderer does not typeset it; the backslashes vanish and the TeX shows raw"
    case Detail.Entity(token, entity) =>
      s"`${token.shown}` is escaped twice — the page shows `${entity.shown}` instead of the character"
    case Detail.Tag(name, fault) =>
      fault match
        case TagFault.Unknown =>
          s"`<${name.shown}>` is not an HTML element (XML from a publisher's abstract?) — the browser drops the tag and keeps its text; write the text without it"
        case TagFault.Unopened       => s"`</${name.shown}>` closes nothing"
        case TagFault.UnclosedInline => s"`<${name.shown}>` is never closed — the rest of the paragraph takes its style"
        case TagFault.UnclosedBlock  => s"`<${name.shown}>` is never closed — everything after it is inside it"
    case Detail.LinkSpace => "a space between `]` and `(` — this is not a link; the brackets and the URL show as text"
    case Detail.LinkUnclosed =>
      "a link whose `(target)` is not closed (or contains a space) — the brackets and URL show as text"
    case Detail.AutolinkUnclosed =>
      "`<url` without its closing `>` — it is not a link; the bracket and URL show as text"
    case Detail.LinkInvisible       => "a link with no text — nothing to click shows on the page"
    case Detail.LinkTargetMissing   => "a link with an empty `()` target — it goes nowhere"
    case Detail.Url                 => "a bare URL — the renderer does not make it a link, so it cannot be clicked"
    case Detail.WikiPath(url, wiki) =>
      s"a Markdown link to a wiki page (`${url.shown}`) — it does not reach the link graph or the cited list, and the path breaks off the server; write ${wiki.shown}"
    case Detail.Wiki(raw, target, fault) =>
      fault match
        case WikiFault.Embed =>
          "an Obsidian embed `![[…]]` — the page shows it as literal text; link it with [[…]] or attach the file as an asset"
        case WikiFault.Empty =>
          s"`${raw.shown}` links to nothing (an anchor alone) — it shows literally with its brackets"
        case WikiFault.Path    => s"`${raw.shown}` names a file path, not a page — it shows literally with its brackets"
        case WikiFault.Invalid =>
          s"`${raw.shown}` is not a slug or citekey (lower case, no spaces) — it shows literally with its brackets"
        case WikiFault.Escaped =>
          "an escaped wikilink `\\[\\[…\\]\\]` — the page un-escapes it, but every other reader (Obsidian, the exported wiki) shows the brackets as text"
        case WikiFault.Padded =>
          s"spaces inside `${raw.shown}` — the page trims them, other readers look for a page named \"${target.shown}\""
        case WikiFault.MissingLeft  => s"`${raw.shown}` is one `[` short — it shows as text instead of a link"
        case WikiFault.MissingRight => s"`${raw.shown}` is one `]` short — it shows as text instead of a link"
    case Detail.Unresolved(target) =>
      s"[[${target.shown}]] names no source and no article — it renders as plain text; check the citekey (`histmersion search`) or the slug"
    case Detail.Bare(names) =>
      val listed = names.take(3).map(name => s"`${name.shown}`").mkString(", ")
      val rest = if names.size > 3 then s" (+${names.size - 3} more)" else ""
      val verb = if names.size == 1 then "is a citekey" else "are citekeys"
      val first = names.headOption.fold("")(_.shown)
      s"$listed$rest $verb written as plain text — not a link and not counted as cited; write [[$first]]"
    case Detail.ImageEmpty       => "an image with no source — it renders as a broken image"
    case Detail.ImageLocal(path) =>
      s"an image at a local path (`${path.shown}`) — the server cannot serve it, so it renders broken; attach it as an asset"
    case Detail.Footnote(label, form, pairing) =>
      val noun = form match
        case FootnoteForm.Definition => "definition"
        case FootnoteForm.Marker     => "marker"
      val other = (form, pairing) match
        case (_, Pairing.Paired)                        => ""
        case (FootnoteForm.Definition, Pairing.Missing) => " (and nothing in the text refers to it)"
        case (FootnoteForm.Marker, Pairing.Missing)     => " (and its note is never defined)"
      s"a footnote $noun `[^${label.shown}]`$other — the renderer has no footnotes, so it shows literally; put the note in the sentence"
    case Detail.HeadingSpace(marker, first) =>
      s"`${marker.shown}` with no space after it is not a heading — it shows as `${marker.shown}${first.shown}` text"
    case Detail.HeadingTrailing          => "a `#` stuck to the end of the heading text shows as part of the heading"
    case Detail.Setext(underline, title) =>
      if underline.shown.startsWith("-") then
        s"`${underline.shown}` right under a line of text turns that text (\"${title.shown.take(40)}\") into a heading instead of drawing a rule"
      else
        s"`${underline.shown}` under a line of text makes it a top-level heading — write `# ${title.shown.take(30)}` if that is meant"
    case Detail.EmptyHeading         => "an empty heading"
    case Detail.NestedHeading        => "a heading inside a list item — it renders inside the bullet, not as a section"
    case Detail.SecondTitle(purpose) =>
      purpose match
        case Purpose.Article =>
          "a second `#` title: the page shows the first as the title and this one as a second, equally large title — use `##`"
        case Purpose.Source => "a second `#` heading — use `##` for sections"
    case Detail.SkippedLevel(before, after) =>
      s"jumps from a level-${before.shown} heading to level ${after.shown} — a level is skipped"
    case Detail.RepeatedHeading(level, title, first) =>
      s"`${"#" * level.value} ${title.shown}` already appears at line ${first.shown} — the section is written twice"
    case Detail.SourcesCited =>
      "the page generates \"Sources cited\" from the [[citekey]] links — a hand-written one duplicates it and goes stale"
    case Detail.GluedList(form) =>
      val extra = form match
        case ListForm.Numbers => " (a numbered list may only interrupt a paragraph when it starts at 1)"
        case ListForm.Bullets => ""
      s"list items right under a paragraph line with no blank line between — the renderer runs them into the paragraph as one line of text$extra"
    case Detail.BulletChange(before, after) =>
      s"the bullet changes from `${before.shown}` to `${after.shown}` — the renderer starts a second list here, with a gap"
    case Detail.Numbering(written, expected) =>
      def listed(numbers: Vector[Number]): String =
        numbers.take(6).map(_.shown).mkString(", ") + (if numbers.size > 6 then ", …" else "")
      s"the list is numbered ${listed(written)} but renders as ${listed(expected)} — the written numbers are ignored"

  private def word(rule: Rule): String = rule match
    case Rule.Frontmatter         => "frontmatter"
    case Rule.WrappedInFence      => "wrapped-in-fence"
    case Rule.UnclosedFence       => "unclosed-fence"
    case Rule.IndentedCode        => "indented-code"
    case Rule.LiteralEscape       => "literal-escape"
    case Rule.AgentChatter        => "agent-chatter"
    case Rule.Placeholder         => "placeholder"
    case Rule.TableNotRendered    => "table-not-rendered"
    case Rule.TableColumns        => "table-columns"
    case Rule.Emphasis            => "emphasis"
    case Rule.CodeSpan            => "code-span"
    case Rule.Strikethrough       => "strikethrough"
    case Rule.Math                => "math"
    case Rule.HtmlEntity          => "html-entity"
    case Rule.HtmlTag             => "html-tag"
    case Rule.LinkSyntax          => "link-syntax"
    case Rule.LinkEmpty           => "link-empty"
    case Rule.BareUrl             => "bare-url"
    case Rule.WikiPathLink        => "wiki-path-link"
    case Rule.Wikilink            => "wikilink"
    case Rule.WikilinkUnresolved  => "wikilink-unresolved"
    case Rule.BareCitekey         => "bare-citekey"
    case Rule.Image               => "image"
    case Rule.Footnote            => "footnote"
    case Rule.HeadingSyntax       => "heading-syntax"
    case Rule.SetextHeading       => "setext-heading"
    case Rule.HeadingLevel        => "heading-level"
    case Rule.DuplicateHeading    => "duplicate-heading"
    case Rule.SourcesCitedSection => "sources-cited-section"
    case Rule.ListGlued           => "list-glued"
    case Rule.ListMarkers         => "list-markers"

  private def wire(rule: Rule): FormatRule = rule match
    case Rule.Frontmatter         => FormatRule.Frontmatter
    case Rule.WrappedInFence      => FormatRule.WrappedInFence
    case Rule.UnclosedFence       => FormatRule.UnclosedFence
    case Rule.IndentedCode        => FormatRule.IndentedCode
    case Rule.LiteralEscape       => FormatRule.LiteralEscape
    case Rule.AgentChatter        => FormatRule.AgentChatter
    case Rule.Placeholder         => FormatRule.Placeholder
    case Rule.TableNotRendered    => FormatRule.TableNotRendered
    case Rule.TableColumns        => FormatRule.TableColumns
    case Rule.Emphasis            => FormatRule.Emphasis
    case Rule.CodeSpan            => FormatRule.CodeSpan
    case Rule.Strikethrough       => FormatRule.Strikethrough
    case Rule.Math                => FormatRule.Math
    case Rule.HtmlEntity          => FormatRule.HtmlEntity
    case Rule.HtmlTag             => FormatRule.HtmlTag
    case Rule.LinkSyntax          => FormatRule.LinkSyntax
    case Rule.LinkEmpty           => FormatRule.LinkEmpty
    case Rule.BareUrl             => FormatRule.BareUrl
    case Rule.WikiPathLink        => FormatRule.WikiPathLink
    case Rule.Wikilink            => FormatRule.Wikilink
    case Rule.WikilinkUnresolved  => FormatRule.WikilinkUnresolved
    case Rule.BareCitekey         => FormatRule.BareCitekey
    case Rule.Image               => FormatRule.Image
    case Rule.Footnote            => FormatRule.Footnote
    case Rule.HeadingSyntax       => FormatRule.HeadingSyntax
    case Rule.SetextHeading       => FormatRule.SetextHeading
    case Rule.HeadingLevel        => FormatRule.HeadingLevel
    case Rule.DuplicateHeading    => FormatRule.DuplicateHeading
    case Rule.SourcesCitedSection => FormatRule.SourcesCitedSection
    case Rule.ListGlued           => FormatRule.ListGlued
    case Rule.ListMarkers         => FormatRule.ListMarkers

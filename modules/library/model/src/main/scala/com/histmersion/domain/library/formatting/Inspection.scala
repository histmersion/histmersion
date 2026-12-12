package com.histmersion
package domain.library.formatting

import domain.library.formatting.Format.*

import java.lang.StringBuilder as JavaStringBuilder
import java.util.Locale
import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.collection.Searching.{Found, InsertionPoint}
import scala.collection.mutable.{ArrayBuffer, BitSet, Map as MutableMap, Set as MutableSet}
import scala.util.matching.Regex

private[formatting] object Inspection:
  private def wiki: Regex = """(!?)\\?\[\\?\[([^\[\]\n]+?)\\?\]\\?\]""".r
  private def slug: Regex = """[a-z0-9][a-z0-9_.-]*""".r
  private def fence: Regex = """^ {0,3}(`{3,}|~{3,})\s*([\w-]*)\s*$""".r
  private def delimiter: Regex = """^\s*\|?\s*:?-+:?\s*(?:\|\s*:?-+:?\s*)*\|?\s*$""".r
  private def url: Regex = """https?://[^\s<>()\[\]"'`]+""".r
  private def citekey: Regex = """(?<![\w/\[#.\-@])([a-z][a-z-]*\d{4}[a-z]?(?:_[a-z0-9]+)+)(?![\w\]-])""".r
  def lookups(texts: Vector[Text]): Set[Text] =
    texts.flatMap { text =>
      val whole = text.value
      val linked = wiki
        .findAllMatchIn(whole)
        .flatMap(found =>
          val name = captured(found, 2).takeWhile(_ != '|').takeWhile(_ != '#').trim.toLowerCase(Locale.ROOT)
          Option.when(slug.matches(name))(Text.of(name))
        )
      linked.toVector ++ citekey.findAllMatchIn(whole).map(found => Text.of(captured(found, 1))).toVector
    }.toSet

  private def metadata: Set[String] =
    Set(
      "title",
      "slug",
      "type",
      "kind",
      "summary",
      "tags",
      "regions",
      "period",
      "period_start",
      "period_end",
      "periodstart",
      "periodend",
      "citekey",
      "doi",
      "authors",
      "author",
      "year",
      "status",
      "date",
      "topics",
      "venue",
      "aliases",
      "created",
      "updated",
      "source",
      "sources",
      "description",
      "lang",
      "language",
      "cssclass",
      "cssclasses",
      "publish"
    )
  private def tags: Set[String] =
    Set(
      "a",
      "abbr",
      "b",
      "bdi",
      "bdo",
      "blockquote",
      "br",
      "caption",
      "cite",
      "code",
      "col",
      "colgroup",
      "dd",
      "del",
      "details",
      "dfn",
      "div",
      "dl",
      "dt",
      "em",
      "figcaption",
      "figure",
      "h1",
      "h2",
      "h3",
      "h4",
      "h5",
      "h6",
      "hr",
      "i",
      "img",
      "ins",
      "kbd",
      "li",
      "mark",
      "ol",
      "p",
      "pre",
      "q",
      "s",
      "samp",
      "section",
      "small",
      "span",
      "strong",
      "sub",
      "summary",
      "sup",
      "table",
      "tbody",
      "td",
      "tfoot",
      "th",
      "thead",
      "time",
      "tr",
      "u",
      "ul",
      "var",
      "wbr",
      "aside",
      "nav",
      "header",
      "footer",
      "article",
      "main",
      "center",
      "font",
      "tt",
      "big",
      "strike"
    )
  private def blockTags: Set[String] =
    Set(
      "div",
      "details",
      "table",
      "blockquote",
      "pre",
      "ul",
      "ol",
      "section",
      "figure",
      "aside",
      "nav",
      "header",
      "footer",
      "article",
      "main",
      "center"
    )

  def checked(input: Text, field: Field, parser: Parser, context: Context): Vector[Issue] =
    val text = input.value
    if text.trim.isEmpty then Vector.empty
    else
      val starts = Vector(0) ++ text.indices.filter(text.charAt(_) == '\n').map(_ + 1)
      def lineAt(offset: Int): Int =
        starts.search(offset) match
          case Found(index)          => index
          case InsertionPoint(point) => point - 1
      def line(index: Int): String =
        text.substring(starts(index), if index + 1 < starts.length then starts(index + 1) - 1 else text.length)
      def edit(start: Int, end: Int, replacement: String): Edit =
        Edit(start = Number.of(start), end = Number.of(end), replacement = Text.of(replacement))
      val found = ArrayBuffer.empty[Issue]
      def add(
          rule: Rule,
          offset: Int,
          length: Int,
          detail: Detail,
          edits: Vector[Edit] = Vector.empty,
          repair: Option[Repair] = None,
          severity: Option[Severity] = None
      ): Unit =
        val at = offset.max(0).min(text.length)
        val row = lineAt(at)
        val column = at - starts(row)
        val whole = line(row)
        val from = (column - 20).max(0)
        val until = (column + length.max(0) + 40).min(whole.length)
        val excerpt = whole.substring(from, until).trim
        val shortened = if excerpt.length > 80 then excerpt.take(79) + "…" else excerpt
        found += Issue(
          rule = rule,
          severity = severity.getOrElse(rule.severity),
          field = field,
          line = Number.of(row + 1),
          column = Number.of(column + 1),
          excerpt = Text.of(
            (if from > 0 then "…" else "") + shortened +
              (if until < whole.length && excerpt.length <= 80 then "…" else "")
          ),
          detail = detail,
          edits = edits,
          repair = repair.filter(_ => edits.nonEmpty)
        )

      val links = wiki.findAllMatchIn(text).toVector
      def target(raw: String): Option[String] =
        val name = raw.takeWhile(_ != '|').takeWhile(_ != '#').trim.toLowerCase(Locale.ROOT)
        Option.when(slug.matches(name))(name)
      val masking = new JavaStringBuilder(text)
      links.filter(m => captured(m, 1).isEmpty && target(captured(m, 2)).nonEmpty).foreach { m =>
        (m.start until m.end).foreach(index => masking.setCharAt(index, 'W'))
      }
      val masked = masking.toString
      val nodes = parser.nodes(Text.of(masked))
      def withinCode(node: Node): Boolean = node.ancestors.exists(codeKind)
      val code = BitSet.empty
      val literal = BitSet.empty
      nodes.foreach { node =>
        if codeKind(node.kind) then code ++= node.start.value until node.end.value
        if node.kind == Kind.Text && !withinCode(node) then literal ++= node.start.value until node.end.value
      }
      def escaped(index: Int): Boolean =
        var before = index - 1
        while before >= 0 && text.charAt(before) == '\\' do before -= 1
        (index - before - 1) % 2 == 1
      def isLiteral(index: Int): Boolean = literal.contains(index) && !escaped(index)
      def inCode(row: Int): Boolean =
        val whole = line(row)
        whole.trim.nonEmpty && code.contains(starts(row) + whole.indexWhere(!_.isWhitespace).max(0))
      def maskedLine(row: Int): String = masked.substring(starts(row), starts(row) + line(row).length)
      def next(node: Node): Option[Node] =
        node.next.flatMap(at => nodes.lift(at.value))
      def nodeAdd(node: Node, rule: Rule, detail: Detail): Unit =
        add(rule = rule, offset = node.start.value, length = node.end.value - node.start.value, detail = detail)

      var wrapped = Option.empty[Int]
      var frontmatterEnd = Option.empty[Int]
      starts.indices.find(row => line(row).trim.nonEmpty).foreach { first =>
        val initial = line(first)
        fence.findFirstMatchIn(initial).foreach { opening =>
          val last = starts.indices.reverse.find(row => row > first && line(row).trim.nonEmpty)
          val marker = captured(opening, 1)
          val closes = last.exists(row => line(row).trim.length >= 3 && line(row).trim.forall(_ == marker.charAt(0)))
          val bodyEnd = last.filter(_ => closes).getOrElse(starts.length)
          val looksMarkdown = (first + 1 until bodyEnd).exists { row =>
            val content = line(row)
            content.startsWith("#") || content.contains("[[") || content.startsWith("- ")
          }
          val info = captured(opening, 2).toLowerCase(Locale.ROOT)
          if looksMarkdown && (info == "markdown" || info == "md" || (info.isEmpty && closes)) then
            wrapped = Some(starts(first))
            val removals = Vector(
              edit(start = starts(first), end = (starts(first) + initial.length + 1).min(text.length), replacement = "")
            ) ++
              last
                .filter(_ => closes)
                .toVector
                .map(row =>
                  edit(
                    start = starts(row),
                    end = (starts(row) + line(row).length + 1).min(text.length),
                    replacement = ""
                  )
                )
            add(
              rule = Rule.WrappedInFence,
              offset = starts(first),
              length = initial.length,
              detail = Detail.Wrapped,
              edits = removals,
              repair = Some(Repair.Wrapper)
            )
        }
        def after(row: Int): Int =
          val end = starts(row) + line(row).length
          val following = text.indexWhere(ch => ch != '\n' && ch != '\r', end)
          if following < 0 then text.length else following
        def key(row: Int): Option[String] =
          """^([A-Za-z_][\w-]*)\s*:""".r.findFirstMatchIn(line(row)).map(m => captured(m, 1).toLowerCase(Locale.ROOT))
        if initial.trim == "---" then
          (first + 1 until (first + 60).min(starts.length))
            .find(row => Set("---", "...").contains(line(row).trim))
            .foreach { last =>
              val rows = (first + 1 until last).filter(row => line(row).trim.nonEmpty)
              val keys = rows.flatMap(key).toVector
              val unindented = rows.count(row => !line(row).startsWith(" ") && !line(row).trim.startsWith("- "))
              if keys.nonEmpty && keys.size * 2 >= unindented then
                frontmatterEnd = Some(starts(last) + line(last).length)
                val edits = if keys.forall(metadata.contains) then
                  Vector(edit(start = starts(first), end = after(last), replacement = ""))
                else Vector.empty
                add(
                  rule = Rule.Frontmatter,
                  offset = starts(first),
                  length = 3,
                  detail = Detail.Frontmatter(keys.map(Text.of)),
                  edits = edits,
                  repair = Some(Repair.Frontmatter)
                )
            }
        else
          val rows = (first until starts.length).takeWhile(row =>
            """^([A-Za-z_][\w-]*)\s*:\s""".r.findFirstIn(line(row) + " ").nonEmpty && key(row).exists(metadata.contains)
          )
          rows.lastOption.filter(_ => rows.size >= 2).foreach { last =>
            add(
              rule = Rule.Frontmatter,
              offset = starts(first),
              length = initial.length,
              detail = Detail.Metadata(Number.of(rows.size), Text.of(initial.takeWhile(_ != ':'))),
              edits = Vector(edit(start = starts(first), end = after(last), replacement = "")),
              repair = Some(Repair.Metadata)
            )
          }
      }

      nodes.foreach { node =>
        val start = node.start.value
        val end = node.end.value
        node.kind match
          case Kind.Fence if node.closing.value.isEmpty && !wrapped.contains(start) =>
            val marker = node.marker.value
            val shorter = (lineAt(start) + 1 until starts.length).exists(row =>
              fence
                .findFirstMatchIn(line(row))
                .exists(m => captured(m, 2).isEmpty && captured(m, 1).charAt(0) == marker.charAt(0))
            )
            add(
              rule = Rule.UnclosedFence,
              offset = start,
              length = marker.length,
              detail = Detail.Fence(node.marker, if shorter then Closing.Shorter else Closing.Missing)
            )
          case Kind.Indented =>
            val edits = if node.ancestors == Set(Kind.Document) then
              (lineAt(start) to lineAt((end - 1).max(start))).toVector.flatMap { row =>
                val width = line(row).takeWhile(ch => ch == ' ' || ch == '\t').length
                Option.when(width > 0)(edit(start = starts(row), end = starts(row) + width, replacement = ""))
              }
            else Vector.empty
            add(
              rule = Rule.IndentedCode,
              offset = start,
              length = 20,
              detail = Detail.Indented,
              edits = edits,
              repair = Some(Repair.Indentation)
            )
          case Kind.Document | Kind.Fence | Kind.Code | Kind.Text | Kind.Emphasis | Kind.Strong | Kind.Link |
              Kind.Reference | Kind.Image | Kind.Html | Kind.Heading | Kind.Paragraph | Kind.Table | Kind.Bullets |
              Kind.Ordered | Kind.Item | Kind.Other =>
            ()
      }

      def cells(row: String): Int =
        val trimmed = row.trim.stripPrefix("|")
        val body = if trimmed.endsWith("|") && !trimmed.endsWith("\\|") then trimmed.dropRight(1) else trimmed
        var index = 0
        var inside = false
        var count = 1
        while index < body.length do
          body.charAt(index) match
            case '`'            => inside = !inside
            case '\\'           => index += 1
            case '|' if !inside => count += 1
            case _              => ()
          index += 1
        count
      def pipe(row: Int): Boolean =
        val body = maskedLine(row).trim
        !inCode(row) && (body.startsWith("|") ||
          (body.count(_ == '|') >= 2 && !delimiter.matches(body) && body.contains(" | ")) ||
          (body.contains("|") && delimiter.matches(body) && body.contains("-")))
      val tables = nodes
        .filter(_.kind == Kind.Table)
        .map(node => (lineAt(node.start.value), lineAt((node.end.value - 1).max(node.start.value))))
      var row = 0
      while row < starts.length do
        if pipe(row) then
          val first = row
          while row < starts.length && pipe(row) do row += 1
          val last = row - 1
          tables.find((from, until) => first >= from && first <= until) match
            case Some((from, until)) =>
              val expected = cells(maskedLine(from))
              (from + 2 to until).foreach { current =>
                val actual = cells(maskedLine(current))
                if actual != expected then
                  add(
                    rule = Rule.TableColumns,
                    offset = starts(current),
                    length = line(current).length,
                    detail = Detail.TableCells(actual = Number.of(actual), expected = Number.of(expected))
                  )
              }
              if until + 1 < starts.length && line(until + 1).trim.nonEmpty && !line(until + 1).contains("|") &&
                !inCode(until + 1) && cells(maskedLine(until)) < expected
              then
                add(
                  rule = Rule.TableColumns,
                  offset = starts(until + 1),
                  length = line(until + 1).length,
                  detail = Detail.TableContinuation,
                  severity = Some(Severity.Error)
                )
            case None if last > first =>
              val width = cells(maskedLine(first))
              val second = maskedLine(first + 1)
              if !delimiter.matches(second.trim) then
                add(
                  rule = Rule.TableNotRendered,
                  offset = starts(first),
                  length = line(first).length,
                  detail = Detail.TableDelimiter(Number.of(last - first + 1))
                )
              else if width != cells(second) then
                add(
                  rule = Rule.TableNotRendered,
                  offset = starts(first),
                  length = line(first).length,
                  detail = Detail.TableWidth(header = Number.of(width), delimiter = Number.of(cells(second)))
                )
              else if first > 0 && line(first - 1).trim.nonEmpty && !inCode(first - 1) then
                add(
                  rule = Rule.TableNotRendered,
                  offset = starts(first),
                  length = line(first).length,
                  detail = Detail.TableGlued,
                  edits = Vector(edit(start = starts(first), end = starts(first), replacement = "\n")),
                  repair = Some(Repair.TableBlank)
                )
              else
                add(
                  rule = Rule.TableNotRendered,
                  offset = starts(first),
                  length = line(first).length,
                  detail = Detail.TableUnparsed
                )
            case None => ()
        else row += 1

      val emphasisLines = MutableSet.empty[Int]
      def intraword(at: Int, width: Int): Boolean =
        at > 0 && at + width < text.length && text.charAt(at - 1).isLetterOrDigit && text
          .charAt(at + width)
          .isLetterOrDigit
      def emphasis(at: Int, mark: String): Unit =
        val row = lineAt(at)
        val marker = mark.take(2)
        val quoted = Pattern.quote(marker)
        val spaces = (quoted + "([ \\t]+)([^*_\\n]*?[^ \\t*_])([ \\t]*)" + quoted + "|" +
          quoted + "([^ \\t*_][^*_\\n]*?)([ \\t]+)" + quoted).r
        spaces.findAllMatchIn(line(row)).find(m => m.start <= at - starts(row) && at - starts(row) < m.end) match
          case Some(m) =>
            val inner = Option(m.group(2)).orElse(Option(m.group(4))).getOrElse(marker)
            add(
              rule = Rule.Emphasis,
              offset = starts(row) + m.start,
              length = m.end - m.start,
              detail = Detail.EmphasisSpace(Text.of(marker)),
              edits = Vector(
                edit(start = starts(row) + m.start, end = starts(row) + m.end, replacement = marker + inner + marker)
              ),
              repair = Some(Repair.EmphasisSpace)
            )
          case None =>
            val odd = Pattern.compile(quoted).matcher(line(row)).results().count() % 2 == 1
            add(
              rule = Rule.Emphasis,
              offset = at,
              length = mark.length,
              detail = if odd then Detail.EmphasisOdd(Text.of(marker)) else Detail.EmphasisUnpaired(Text.of(marker))
            )
      var index = 0
      while index < text.length do
        if isLiteral(index) then
          val character = text.charAt(index)
          val row = lineAt(index)
          val before = if index > 0 then text.charAt(index - 1) else ' '
          val after = if index + 1 < text.length then text.charAt(index + 1) else ' '
          if (character == '*' || character == '_') && after == character && isLiteral(index + 1) then
            var end = index + 2
            while end < text.length && text.charAt(end) == character do end += 1
            val width = end - index
            if !emphasisLines.contains(row) && !(character == '_' && intraword(at = index, width = width)) then
              emphasisLines += row
              emphasis(index, character.toString * width.min(3))
            index += width - 1
          else if character == '*' && nodes.exists(n =>
              (n.kind == Kind.Emphasis || n.kind == Kind.Strong) && (n.start.value == index + 1 || n.end.value == index)
            )
          then
            if emphasisLines.add(row) then
              add(rule = Rule.Emphasis, offset = index, length = 1, detail = Detail.StrayStar)
          else if character == '_' && !intraword(at = index, width = 1) then
            val opens = !before.isLetterOrDigit && before != '_' && before != '\\' && after.isLetterOrDigit
            val closes =
              (before.isLetterOrDigit || ".,;:!?)".contains(before)) && !after.isLetterOrDigit && after != '_'
            val inUrl =
              url.findAllMatchIn(line(row)).exists(m => index - starts(row) >= m.start && index - starts(row) < m.end)
            if (opens || closes) && !inUrl && emphasisLines.add(row) then
              add(rule = Rule.Emphasis, offset = index, length = 1, detail = Detail.Underscore)
          else if character == '`' then
            val curly = line(row).drop(index - starts(row) + 1).exists(ch => "’‘´".contains(ch))
            add(
              rule = Rule.CodeSpan,
              offset = index,
              length = 1,
              detail = if curly then Detail.CurlyBacktick else Detail.Backtick
            )
          else if character == '~' && after == '~' && isLiteral(index + 1) then
            val closing = text.indexOf("~~", index + 2)
            if closing > index + 2 && lineAt(closing) == row then
              add(rule = Rule.Strikethrough, offset = index, length = closing - index + 2, detail = Detail.Struck)
              index = closing + 1
          else if character == '\\' && "ntr".contains(after) then
            val replacement = after match
              case 'n' => "\n"
              case 't' => " "
              case _   => ""
            val letter = Text.of(after.toString)
            add(
              rule = Rule.LiteralEscape,
              offset = index,
              length = 2,
              detail = Detail.Escape(letter),
              edits = Vector(edit(start = index, end = index + 2, replacement = replacement)),
              repair = Some(Repair.Escape(letter))
            )
            index += 1
        index += 1

      val starred = MutableSet.empty[Int]
      nodes.filter(n => (n.kind == Kind.Emphasis || n.kind == Kind.Strong) && !withinCode(n)).foreach { node =>
        val start = node.start.value
        val end = node.end.value
        val width = if node.kind == Kind.Strong then 2 else 1
        if text.charAt(start) == '*' && end - start > 2 * width then
          val before = if start > 0 then text.charAt(start - 1) else ' '
          val after = if end < text.length then text.charAt(end) else ' '
          val inner = text.substring(start + width, end - width)
          val oddOpen = before.isLetterOrDigit || before == '/' || before == '-'
          val oddClose = after.isLetterOrDigit
          if ((inner.exists(_.isWhitespace) && (oddOpen || oddClose)) || (oddClose && !inner.last.isLetterOrDigit)) &&
            inner.headOption.exists(_.isLetterOrDigit) && starred.add(lineAt(start))
          then nodeAdd(node, Rule.Emphasis, Detail.Starred)
      }

      nodes.filterNot(withinCode).foreach { node =>
        val start = node.start.value
        val end = node.end.value
        val content = node.text.value
        val destination = node.url.value.trim
        node.kind match
          case Kind.Reference if content.startsWith("^") =>
            val label = content.drop(1)
            val definition = next(node).exists(n => n.kind == Kind.Text && n.text.value.startsWith(":"))
            val other = if definition then masked.indexOf(s"[^$label]") != start else masked.contains(s"[^$label]:")
            nodeAdd(
              node,
              Rule.Footnote,
              Detail.Footnote(
                Text.of(label),
                if definition then FootnoteForm.Definition else FootnoteForm.Marker,
                if other then Pairing.Paired else Pairing.Missing
              )
            )
          case Kind.Reference if node.form != Form.Defined =>
            next(node).filter(_.kind == Kind.Text).foreach { following =>
              val after = following.text.value
              """^(\s+)\((?:https?://|www\.|/|#|\.{1,2}/)[^)\s]*\)""".r.findFirstMatchIn(after) match
                case Some(m) =>
                  add(
                    rule = Rule.LinkSyntax,
                    offset = start,
                    length = end - start + m.end,
                    detail = Detail.LinkSpace,
                    edits = Vector(
                      edit(
                        start = following.start.value,
                        end = following.start.value + captured(m, 1).length,
                        replacement = ""
                      )
                    ),
                    repair = Some(Repair.LinkSpace)
                  )
                case None =>
                  if """^\((?:https?://|www\.|/|#|\.{1,2}/)[^)\s]*(?:\s|$)""".r.findFirstIn(after).nonEmpty ||
                    (after.startsWith("(") && !after.contains(")"))
                  then
                    add(rule = Rule.LinkSyntax, offset = start, length = end - start + 20, detail = Detail.LinkUnclosed)
            }
          case Kind.Link =>
            val hasChildren = nodes.exists(_.parent.contains(Number.of(nodes.indexOf(node))))
            if content.trim.isEmpty && !hasChildren then nodeAdd(node, Rule.LinkEmpty, Detail.LinkInvisible)
            else if destination.isEmpty then nodeAdd(node, Rule.LinkEmpty, Detail.LinkTargetMissing)
            else
              """^(?:\.{0,2}/)?(?:[\w.-]+/)*([\w.-]+)\.md(?:#.*)?$|^/(?:article|source)/([a-z0-9_.-]+)/?$""".r
                .findFirstMatchIn(destination)
                .foreach { m =>
                  val name =
                    Option(m.group(1)).orElse(Option(m.group(2))).getOrElse(destination).toLowerCase(Locale.ROOT)
                  val label = content.trim
                  val same = label.isEmpty || label
                    .toLowerCase(Locale.ROOT) == name || label.toLowerCase(Locale.ROOT) == name.replace("_", " ")
                  val explicit = if same then "" else "|" + label.replace("|", "-").replace("]", ")").replace("[", "(")
                  val link = s"[[$name$explicit]]"
                  val edits = if slug.matches(name) then Vector(edit(start = start, end = end, replacement = link))
                  else Vector.empty
                  add(
                    rule = Rule.WikiPathLink,
                    offset = start,
                    length = end - start,
                    detail = Detail.WikiPath(url = Text.of(destination), wiki = Text.of(link)),
                    edits = edits,
                    repair = Some(Repair.Write(Text.of(link)))
                  )
                }
          case Kind.Image =>
            if destination.isEmpty then nodeAdd(node, Rule.Image, Detail.ImageEmpty)
            else if """^(?:file:|/(?:Users|home|tmp|var|private|Volumes|mnt)/|[A-Za-z]:\\|\.\.?/|figures/)""".r
                .findFirstIn(destination)
                .nonEmpty &&
              !(field == Field.Notes && destination.contains("figures/"))
            then nodeAdd(node, Rule.Image, Detail.ImageLocal(Text.of(destination.take(40))))
          case Kind.Document | Kind.Fence | Kind.Indented | Kind.Code | Kind.Text | Kind.Emphasis | Kind.Strong |
              Kind.Reference | Kind.Html | Kind.Heading | Kind.Paragraph | Kind.Table | Kind.Bullets | Kind.Ordered |
              Kind.Item | Kind.Other =>
            ()
      }

      val opened = ArrayBuffer.empty[(String, Int)]
      val unknown = MutableSet.empty[String]
      nodes.filter(_.kind == Kind.Html).foreach { node =>
        """<(/?)([A-Za-z][A-Za-z0-9:-]*)\b[^<>]*?(/?)>""".r.findAllMatchIn(node.text.value).foreach { m =>
          val name = captured(m, 2).toLowerCase(Locale.ROOT)
          val at = node.start.value + m.start
          if name != "insert" then
            if !tags.contains(name) then
              if captured(m, 1).isEmpty && unknown.add(name) then
                add(
                  rule = Rule.HtmlTag,
                  offset = at,
                  length = matched(m).length,
                  detail = Detail.Tag(Text.of(name), TagFault.Unknown)
                )
            else if captured(m, 1).nonEmpty then
              val index = opened.lastIndexWhere((tag, _) => tag == name)
              if index < 0 then
                add(
                  rule = Rule.HtmlTag,
                  offset = at,
                  length = matched(m).length,
                  detail = Detail.Tag(Text.of(name), TagFault.Unopened)
                )
              else
                val _ = opened.remove(index)
            else if captured(m, 3).isEmpty && !Set("br", "hr", "img", "wbr", "col").contains(name) then
              opened += ((name, at))
        }
      }
      opened.foreach { (name, at) =>
        val block = blockTags.contains(name)
        add(
          rule = Rule.HtmlTag,
          offset = at,
          length = name.length + 2,
          detail = Detail.Tag(Text.of(name), if block then TagFault.UnclosedBlock else TagFault.UnclosedInline),
          severity = Some(if block then Severity.Error else Severity.Warning)
        )
      }

      val headings = nodes.filter(_.kind == Kind.Heading)
      nodes.filter(n => n.kind == Kind.Paragraph && !withinCode(n)).foreach { node =>
        val first = lineAt(node.start.value)
        val last = lineAt((node.end.value - 1).max(node.start.value))
        (first to last).foreach { row =>
          """^( {0,3})(#{1,6})([^\s#])""".r.findFirstMatchIn(line(row)).foreach { m =>
            val hashes = captured(m, 2)
            val rest = line(row).drop(m.end - 1)
            if (hashes.length >= 2 || (rest.headOption.exists(_.isUpper) && rest.contains(' '))) && !rest.headOption
                .exists(_.isDigit)
            then
              val at = starts(row) + captured(m, 1).length + hashes.length
              add(
                rule = Rule.HeadingSyntax,
                offset = starts(row),
                length = line(row).length,
                detail =
                  Detail.HeadingSpace(marker = Text.of(hashes), first = Text.of(rest.takeWhile(!_.isWhitespace))),
                edits = Vector(edit(start = at, end = at, replacement = " ")),
                repair = Some(Repair.HeadingSpace(Text.of(hashes)))
              )
          }
        }
        val items = (first + 1 to last).filter(row => listMarker(maskedLine(row)).nonEmpty)
        items.headOption.foreach { row =>
          val numbered = listMarker(maskedLine(row)).exists(_ == ListForm.Numbers)
          if !numbered || items.size >= 2 then
            add(
              rule = Rule.ListGlued,
              offset = starts(row),
              length = line(row).length,
              detail = Detail.GluedList(if numbered then ListForm.Numbers else ListForm.Bullets),
              edits = Vector(edit(start = starts(row), end = starts(row), replacement = "\n")),
              repair = Some(Repair.ListBlank)
            )
        }
      }
      headings.foreach { node =>
        val title = node.text.value
        if node.form == Form.Setext then
          val row = lineAt((node.end.value - 1).max(node.start.value))
          if !frontmatterEnd.exists(_ >= starts(row)) then
            val underline = line(row).trim
            val edits = if underline.startsWith("-") then
              Vector(edit(start = starts(row), end = starts(row), replacement = "\n"))
            else Vector.empty
            add(
              rule = Rule.SetextHeading,
              offset = starts(row),
              length = line(row).length,
              detail = Detail.Setext(underline = Text.of(underline), title = node.text),
              edits = edits,
              repair = Some(Repair.RuleBlank),
              severity = Some(if edits.nonEmpty then Severity.Error else Severity.Warning)
            )
        else if title.endsWith("#") && !title.endsWith("\\#") then
          val replacement = title.reverse.dropWhile(_ == '#').reverse.stripTrailing
          add(
            rule = Rule.HeadingSyntax,
            offset = node.start.value,
            length = node.end.value - node.start.value,
            detail = Detail.HeadingTrailing,
            edits = Vector(
              edit(start = node.textStart.value, end = node.textStart.value + title.length, replacement = replacement)
            ),
            repair = Some(Repair.HeadingTrailing)
          )
        if title.trim.isEmpty then nodeAdd(node, Rule.HeadingLevel, Detail.EmptyHeading)
        if node.ancestors.contains(Kind.Item) then nodeAdd(node, Rule.HeadingLevel, Detail.NestedHeading)
      }
      val top = headings.filter(n => n.ancestors == Set(Kind.Document) && n.form != Form.Setext)
      top
        .filter(_.level.value == 1)
        .drop(1)
        .foreach(n => nodeAdd(n, Rule.HeadingLevel, Detail.SecondTitle(context.purpose)))
      top.zip(top.drop(1)).foreach { (before, after) =>
        if after.level.value > before.level.value + 1 then
          nodeAdd(after, Rule.HeadingLevel, Detail.SkippedLevel(before = before.level, after = after.level))
      }
      val seen = MutableMap.empty[(Number, String), Node]
      top.foreach { node =>
        val normal = node.text.value.trim.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ")
        if normal.nonEmpty then
          seen.get((node.level, normal)) match
            case Some(first) =>
              nodeAdd(
                node,
                Rule.DuplicateHeading,
                Detail.RepeatedHeading(
                  level = node.level,
                  Text.of(node.text.value.trim),
                  first = Number.of(lineAt(first.start.value) + 1)
                )
              )
            case None => seen.update((node.level, normal), node)
        if context.purpose == Purpose.Article && field == Field.Body && """^sources\s+cited\b""".r
            .findFirstIn(normal)
            .nonEmpty
        then nodeAdd(node, Rule.SourcesCitedSection, Detail.SourcesCited)
      }

      nodes.foreach { node =>
        if node.kind == Kind.Bullets then
          next(node)
            .filter(n => n.kind == Kind.Bullets && n.marker != node.marker)
            .foreach(n => nodeAdd(n, Rule.ListMarkers, Detail.BulletChange(before = node.marker, after = n.marker)))
        if node.kind == Kind.Ordered then
          val items = nodes.filter(n => n.kind == Kind.Item && n.parent.contains(Number.of(nodes.indexOf(node))))
          val numbers = items.map(_.marker.value.takeWhile(_.isDigit).toIntOption.getOrElse(0))
          val expected = numbers.indices.map(_ + numbers.headOption.getOrElse(1)).toVector
          if numbers.distinct.size > 1 && numbers != expected then
            val bad = numbers.zip(expected).indexWhere((actual, expected) => actual != expected)
            nodeAdd(
              items(bad),
              Rule.ListMarkers,
              Detail.Numbering(written = numbers.map(Number.of), expected = expected.map(Number.of))
            )
      }

      val dollars = ArrayBuffer.empty[Int]
      starts.indices.filter(row => line(row).trim.nonEmpty && !inCode(row)).foreach { row =>
        val body = line(row)
        val start = starts(row)
        val maskedBody = maskedLine(row)
        val chatter =
          ("(?i)^\\s*(?:[>*_#-]+\\s*)?(?:here(?:'s| is| are) (?:the|your|an?|my|a revised|the revised|the updated)\\b" +
            "|sure[!,.]|certainly[!,.]|absolutely[!,.]|of course[!,.]\\s|great question|as an ai\\b|as a(?:n ai)? language model" +
            "|i hope this helps|let me know if|feel free to|i(?:'ve| have) (?:rewritten|revised|updated|added|written|expanded|drafted|incorporated)\\b" +
            "|below is (?:the|a|an|your)\\b|(?:the )?(?:article|summary|draft) (?:is )?(?:below|above)[.:])").r
        if chatter.findFirstIn(body).nonEmpty then
          add(rule = Rule.AgentChatter, offset = start, length = body.length, detail = Detail.Chatter)
        """\b(?:TODO|FIXME|TBD|XXX)\b|\[(?:citation needed|citation|cite|ref|source)\??\]|<insert[^>\n]*>|\[insert [^\]\n]*\]|\b[Ll]orem ipsum\b|\[\[(?:citekey|slug|todo|TODO)\]\]|\{\{[^}\n]+\}\}""".r
          .findAllMatchIn(body)
          .filterNot(m => code.contains(start + m.start))
          .foreach(m =>
            add(
              rule = Rule.Placeholder,
              offset = start + m.start,
              length = m.end - m.start,
              detail = Detail.Placeholder(Text.of(matched(m).take(40)))
            )
          )
        """\$\$""".r
          .findAllMatchIn(body)
          .filterNot(m => code.contains(start + m.start))
          .foreach(m => dollars += start + m.start)
        """\\\((.+?)\\\)""".r
          .findAllMatchIn(body)
          .filterNot(m => code.contains(start + m.start))
          .filter(m => captured(m, 1).exists(ch => "\\^_=".contains(ch)))
          .foreach(m =>
            add(rule = Rule.Math, offset = start + m.start, length = m.end - m.start, detail = Detail.MathParentheses)
          )
        """&amp;(amp|lt|gt|quot|apos|nbsp|#\d+|#x[0-9a-fA-F]+);""".r
          .findAllMatchIn(body)
          .filterNot(m => code.contains(start + m.start))
          .foreach { m =>
            val replacement = s"&${captured(m, 1)};"
            add(
              rule = Rule.HtmlEntity,
              offset = start + m.start,
              length = m.end - m.start,
              detail = Detail.Entity(token = Text.of(matched(m)), entity = Text.of(replacement)),
              edits = Vector(edit(start = start + m.start, end = start + m.end, replacement = replacement)),
              repair = Some(Repair.Write(Text.of(s"`$replacement`")))
            )
          }
        url.findAllMatchIn(maskedBody).foreach { m =>
          val at = start + m.start
          val destination = matched(m).reverse.dropWhile(ch => ".,;:!?".contains(ch)).reverse
          val before = if m.start > 0 then maskedBody.charAt(m.start - 1) else ' '
          if isLiteral(at) && !"<([\"'".contains(before) then
            add(
              rule = Rule.BareUrl,
              offset = at,
              length = destination.length,
              detail = Detail.Url,
              edits = Vector(edit(start = at, end = at + destination.length, replacement = s"<$destination>")),
              repair = Some(Repair.Url)
            )
        }
        """<(https?://[^>\s]+)(?=\s|$)""".r.findAllMatchIn(maskedBody).filter(m => isLiteral(start + m.start)).foreach {
          m =>
            add(
              rule = Rule.LinkSyntax,
              offset = start + m.start,
              length = m.end - m.start,
              detail = Detail.AutolinkUnclosed,
              edits = Vector(edit(start = start + m.end, end = start + m.end, replacement = ">")),
              repair = Some(Repair.Autolink)
            )
        }
        if !"""(?is)^\s*[_*]{1,2}\s*method\b.*""".r.matches(body) then
          context.citekeys.foreach { known =>
            val bare = citekey
              .findAllMatchIn(maskedBody)
              .filter(m => isLiteral(start + m.start) && known.contains(Text.of(captured(m, 1))))
              .toVector
            bare.headOption.foreach(m =>
              add(
                rule = Rule.BareCitekey,
                offset = start + m.start,
                length = m.end - m.start,
                detail = Detail.Bare(bare.map(m => Text.of(captured(m, 1))).distinct)
              )
            )
          }
      }
      dollars.headOption.foreach(at =>
        add(rule = Rule.Math, offset = at, length = 2, detail = Detail.MathDollars(Number.of(dollars.size)))
      )

      val unresolved = MutableSet.empty[String]
      links.filterNot(m => code.contains(m.start)).foreach { m =>
        val raw = matched(m)
        val inner = captured(m, 2)
        def report(
            fault: WikiFault,
            name: String,
            edits: Vector[Edit] = Vector.empty,
            repair: Option[Repair] = None,
            severity: Option[Severity] = None
        ): Unit =
          add(
            rule = Rule.Wikilink,
            offset = m.start,
            length = raw.length,
            detail = Detail.Wiki(raw = Text.of(raw), target = Text.of(name), fault = fault),
            edits = edits,
            repair = repair,
            severity = severity
          )
        if captured(m, 1).nonEmpty then report(WikiFault.Embed, inner)
        else
          target(inner) match
            case None =>
              val name = inner.takeWhile(_ != '|').trim
              report(
                if name.isEmpty || name.startsWith("#") then WikiFault.Empty
                else if name.contains('/') then WikiFault.Path
                else WikiFault.Invalid,
                name
              )
            case Some(name) =>
              if raw.contains("\\[") then
                val replacement = raw.replace("\\[", "[").replace("\\]", "]")
                report(
                  WikiFault.Escaped,
                  name,
                  Vector(edit(start = m.start, end = m.end, replacement = replacement)),
                  Some(Repair.Unescape),
                  Some(Severity.Warning)
                )
              val written = inner.takeWhile(ch => ch != '|' && ch != '#')
              if written != written.trim && !raw.contains("\\[") then
                val replacement = s"[[${written.trim}${inner.drop(written.length)}]]"
                report(
                  WikiFault.Padded,
                  written,
                  Vector(edit(start = m.start, end = m.end, replacement = replacement)),
                  Some(Repair.Write(Text.of(s"[[${written.trim}]]"))),
                  Some(Severity.Warning)
                )
              if context.resolved.exists(known => !known.contains(Text.of(name))) && unresolved.add(name) then
                add(
                  rule = Rule.WikilinkUnresolved,
                  offset = m.start,
                  length = raw.length,
                  detail = Detail.Unresolved(Text.of(name))
                )
      }
      def inLink(at: Int): Boolean = links.exists(m => at >= m.start && at < m.end)
      """(?<![\[\\!])\[\[([a-z0-9][a-z0-9_.-]*)\](?!\])""".r
        .findAllMatchIn(text)
        .filterNot(m => inLink(m.start) || code.contains(m.start))
        .foreach { m =>
          add(
            rule = Rule.Wikilink,
            offset = m.start,
            length = m.end - m.start,
            detail =
              Detail.Wiki(raw = Text.of(matched(m)), target = Text.of(captured(m, 1)), fault = WikiFault.MissingRight),
            edits = Vector(edit(start = m.end, end = m.end, replacement = "]")),
            repair = Some(Repair.Write(Text.of(s"[[${captured(m, 1)}]]")))
          )
        }
      """(?<![\[\\])\[([a-z][a-z0-9_.-]*(?:_|\d)[a-z0-9_.-]*)\]\](?!\])""".r
        .findAllMatchIn(text)
        .filterNot(m => inLink(m.start) || code.contains(m.start))
        .foreach { m =>
          add(
            rule = Rule.Wikilink,
            offset = m.start,
            length = m.end - m.start,
            detail =
              Detail.Wiki(raw = Text.of(matched(m)), target = Text.of(captured(m, 1)), fault = WikiFault.MissingLeft),
            edits = Vector(edit(start = m.start, end = m.start, replacement = "[")),
            repair = Some(Repair.Write(Text.of(s"[[${captured(m, 1)}]]")))
          )
        }
      found.toVector
        .sortBy(issue => (issue.line.value, issue.column.value, issue.rule.ordinal))
        .distinctBy(issue => (issue.rule, issue.line, issue.column))

  private def captured(found: Regex.Match, index: Int): String =
    found.source.subSequence(found.start(index), found.end(index)).toString

  private def matched(found: Regex.Match): String =
    found.source.subSequence(found.start, found.end).toString

  private def codeKind(kind: Kind): Boolean = kind == Kind.Fence || kind == Kind.Indented || kind == Kind.Code

  private def listMarker(text: String): Option[ListForm] =
    if """^( {0,3})([-*+])\s+\S""".r.findFirstIn(text).nonEmpty then Some(ListForm.Bullets)
    else if """^( {0,3})(\d{1,3})[.)]\s+\S""".r.findFirstIn(text).nonEmpty then Some(ListForm.Numbers)
    else None

  def fixed(text: Text, field: Field, parser: Parser, context: Context): Fixed =
    @tailrec def round(current: Text, count: Int, applied: Vector[Applied]): Fixed =
      if count == 3 then Fixed(current, applied)
      else
        val candidates = checked(current, field, parser, context)
          .filter(_.edits.nonEmpty)
          .sortBy(_.edits.map(_.start.value).min)
        var reach = -1
        val chosen = candidates.filter { issue =>
          val first = issue.edits.map(_.start.value).min
          if first < reach then false
          else
            reach = issue.edits.map(_.end.value).max.max(first + 1)
            true
        }
        val edits = chosen.flatMap(_.edits).sortBy(edit => (-edit.start.value, -edit.end.value))
        val replaced = edits.foldLeft(current.value)((text, edit) =>
          text.substring(0, edit.start.value) + edit.replacement.value + text.substring(edit.end.value)
        )
        if replaced == current.value then Fixed(current, applied)
        else
          round(
            Text.of(replaced),
            count + 1,
            applied ++ chosen.flatMap(issue => issue.repair.map(Applied(issue.rule, issue.line, _)))
          )
    round(text, 0, Vector.empty)

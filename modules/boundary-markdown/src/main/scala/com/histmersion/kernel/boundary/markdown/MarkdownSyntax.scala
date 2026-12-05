package com.histmersion.kernel.boundary.markdown

import com.histmersion.kernel.Newtype
import com.vladsch.flexmark.ast.*
import com.vladsch.flexmark.ext.tables.{TableBlock, TablesExtension}
import com.vladsch.flexmark.parser.Parser
import com.vladsch.flexmark.util.ast.{Document, Node as FlexNode}
import com.vladsch.flexmark.util.data.MutableDataSet
import java.lang.Boolean as Flag
import java.util.List as JavaList
import scala.jdk.CollectionConverters.*

final class MarkdownSyntax private (parser: Parser):
  import MarkdownSyntax.*

  def nodes[M, C](text: M)(using lift: Newtype.Lift[M, String, C]): Vector[Node] =
    val document = parser.parse(lift.raw(text))
    val descendants = document.getDescendants.asScala.toVector
    val indices = descendants.zipWithIndex.toMap
    descendants.map { node =>
      val ancestors = Iterator
        .iterate(Option(node.getParent))(_.flatMap(p => Option(p.getParent)))
        .takeWhile(_.nonEmpty)
        .flatten
        .map(kind)
        .toSet
      val (content, marker, closing, url, level, form) = node match
        case heading: Heading =>
          (
            heading.getText.toString,
            "",
            "",
            "",
            heading.getLevel,
            if heading.isSetextHeading then Form.Setext else Form.Plain
          )
        case fence: FencedCodeBlock =>
          (fence.getInfo.toString, fence.getOpeningMarker.toString, fence.getClosingMarker.toString, "", 0, Form.Plain)
        case link: Link   => (link.getText.toString, "", "", link.getUrl.toString, 0, Form.Plain)
        case image: Image => (image.getText.toString, "", "", image.getUrl.toString, 0, Form.Plain)
        case ref: LinkRef =>
          (ref.getReference.toString, "", "", "", 0, if ref.isDefined then Form.Defined else Form.Plain)
        case list: BulletList      => ("", list.getOpeningMarker.toString, "", "", 0, Form.Plain)
        case item: OrderedListItem => ("", item.getOpeningMarker.toString, "", "", 0, Form.Plain)
        case _                     => (node.getChars.toString, "", "", "", 0, Form.Plain)
      val contentStart = node match
        case heading: Heading => heading.getText.getStartOffset
        case _                => node.getStartOffset
      Node(
        kind = kind(node),
        start = node.getStartOffset,
        end = node.getEndOffset,
        parent = Option(node.getParent).flatMap(indices.get),
        ancestors = ancestors,
        next = Option(node.getNext).flatMap(indices.get),
        text = content,
        textStart = contentStart,
        marker = marker,
        closing = closing,
        url = url,
        level = level,
        form = form
      )
    }

object MarkdownSyntax:
  enum Kind derives CanEqual:
    case Document, Fence, Indented, Code, Text, Emphasis, Strong, Link, Reference, Image, Html, Heading,
      Paragraph, Table, Bullets, Ordered, Item, Other

  enum Form derives CanEqual:
    case Plain, Setext, Defined

  final case class Node(
      kind: Kind,
      start: Int,
      end: Int,
      parent: Option[Int],
      ancestors: Set[Kind],
      next: Option[Int],
      text: String,
      textStart: Int,
      marker: String,
      closing: String,
      url: String,
      level: Int,
      form: Form
  )

  private def kind(node: FlexNode): Kind = node match
    case _: Document                  => Kind.Document
    case _: FencedCodeBlock           => Kind.Fence
    case _: IndentedCodeBlock         => Kind.Indented
    case _: Code                      => Kind.Code
    case _: Text                      => Kind.Text
    case _: Emphasis                  => Kind.Emphasis
    case _: StrongEmphasis            => Kind.Strong
    case _: Link                      => Kind.Link
    case _: LinkRef                   => Kind.Reference
    case _: Image                     => Kind.Image
    case _: HtmlInline | _: HtmlBlock => Kind.Html
    case _: Heading                   => Kind.Heading
    case _: Paragraph                 => Kind.Paragraph
    case _: TableBlock                => Kind.Table
    case _: BulletList                => Kind.Bullets
    case _: OrderedList               => Kind.Ordered
    case _: ListItem                  => Kind.Item
    case _                            => Kind.Other

  def tables: MarkdownSyntax =
    val options = MutableDataSet()
    val _ = options.set(Parser.EXTENSIONS, JavaList.of(TablesExtension.create()))
    val _ = options.set(TablesExtension.COLUMN_SPANS, Flag.FALSE)
    val _ = options.set(TablesExtension.APPEND_MISSING_COLUMNS, Flag.TRUE)
    val _ = options.set(TablesExtension.DISCARD_EXTRA_COLUMNS, Flag.TRUE)
    val _ = options.set(TablesExtension.HEADER_SEPARATOR_COLUMN_MATCH, Flag.TRUE)
    MarkdownSyntax(Parser.builder(options.toImmutable).build())

package com.histmersion.domain.library.formatting

import com.histmersion.kernel.boundary.markdown.MarkdownSyntax

final class MarkdownParser(syntax: MarkdownSyntax) extends Format.Parser:
  def nodes(text: Format.Text): Vector[Format.Node] =
    syntax.nodes(text).map { node =>
      Format.Node(
        kind = MarkdownParser.kind(node.kind),
        start = Format.Number.of(node.start),
        end = Format.Number.of(node.end),
        parent = node.parent.map(n => Format.Number.of(n)),
        ancestors = node.ancestors.map(MarkdownParser.kind),
        next = node.next.map(n => Format.Number.of(n)),
        text = Format.Text.of(node.text),
        textStart = Format.Number.of(node.textStart),
        marker = Format.Text.of(node.marker),
        closing = Format.Text.of(node.closing),
        url = Format.Text.of(node.url),
        level = Format.Number.of(node.level),
        form = MarkdownParser.form(node.form)
      )
    }

object MarkdownParser:
  def tables: Format.Parser = MarkdownParser(MarkdownSyntax.tables)

  private def kind(kind: MarkdownSyntax.Kind): Format.Kind = kind match
    case MarkdownSyntax.Kind.Document  => Format.Kind.Document
    case MarkdownSyntax.Kind.Fence     => Format.Kind.Fence
    case MarkdownSyntax.Kind.Indented  => Format.Kind.Indented
    case MarkdownSyntax.Kind.Code      => Format.Kind.Code
    case MarkdownSyntax.Kind.Text      => Format.Kind.Text
    case MarkdownSyntax.Kind.Emphasis  => Format.Kind.Emphasis
    case MarkdownSyntax.Kind.Strong    => Format.Kind.Strong
    case MarkdownSyntax.Kind.Link      => Format.Kind.Link
    case MarkdownSyntax.Kind.Reference => Format.Kind.Reference
    case MarkdownSyntax.Kind.Image     => Format.Kind.Image
    case MarkdownSyntax.Kind.Html      => Format.Kind.Html
    case MarkdownSyntax.Kind.Heading   => Format.Kind.Heading
    case MarkdownSyntax.Kind.Paragraph => Format.Kind.Paragraph
    case MarkdownSyntax.Kind.Table     => Format.Kind.Table
    case MarkdownSyntax.Kind.Bullets   => Format.Kind.Bullets
    case MarkdownSyntax.Kind.Ordered   => Format.Kind.Ordered
    case MarkdownSyntax.Kind.Item      => Format.Kind.Item
    case MarkdownSyntax.Kind.Other     => Format.Kind.Other

  private def form(form: MarkdownSyntax.Form): Format.Form = form match
    case MarkdownSyntax.Form.Plain   => Format.Form.Plain
    case MarkdownSyntax.Form.Setext  => Format.Form.Setext
    case MarkdownSyntax.Form.Defined => Format.Form.Defined

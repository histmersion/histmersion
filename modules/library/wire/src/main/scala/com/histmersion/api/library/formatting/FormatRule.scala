package com.histmersion
package api.library.formatting

import kernel.Newtype
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

enum FormatRule(val wire: FormatRule.Word) derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
  @named("frontmatter") case Frontmatter extends FormatRule(FormatRule.Word("frontmatter"))
  @named("wrapped-in-fence") case WrappedInFence extends FormatRule(FormatRule.Word("wrapped-in-fence"))
  @named("unclosed-fence") case UnclosedFence extends FormatRule(FormatRule.Word("unclosed-fence"))
  @named("indented-code") case IndentedCode extends FormatRule(FormatRule.Word("indented-code"))
  @named("literal-escape") case LiteralEscape extends FormatRule(FormatRule.Word("literal-escape"))
  @named("agent-chatter") case AgentChatter extends FormatRule(FormatRule.Word("agent-chatter"))
  @named("placeholder") case Placeholder extends FormatRule(FormatRule.Word("placeholder"))
  @named("table-not-rendered") case TableNotRendered extends FormatRule(FormatRule.Word("table-not-rendered"))
  @named("table-columns") case TableColumns extends FormatRule(FormatRule.Word("table-columns"))
  @named("emphasis") case Emphasis extends FormatRule(FormatRule.Word("emphasis"))
  @named("code-span") case CodeSpan extends FormatRule(FormatRule.Word("code-span"))
  @named("strikethrough") case Strikethrough extends FormatRule(FormatRule.Word("strikethrough"))
  @named("math") case Math extends FormatRule(FormatRule.Word("math"))
  @named("html-entity") case HtmlEntity extends FormatRule(FormatRule.Word("html-entity"))
  @named("html-tag") case HtmlTag extends FormatRule(FormatRule.Word("html-tag"))
  @named("link-syntax") case LinkSyntax extends FormatRule(FormatRule.Word("link-syntax"))
  @named("link-empty") case LinkEmpty extends FormatRule(FormatRule.Word("link-empty"))
  @named("bare-url") case BareUrl extends FormatRule(FormatRule.Word("bare-url"))
  @named("wiki-path-link") case WikiPathLink extends FormatRule(FormatRule.Word("wiki-path-link"))
  @named("wikilink") case Wikilink extends FormatRule(FormatRule.Word("wikilink"))
  @named("wikilink-unresolved") case WikilinkUnresolved extends FormatRule(FormatRule.Word("wikilink-unresolved"))
  @named("bare-citekey") case BareCitekey extends FormatRule(FormatRule.Word("bare-citekey"))
  @named("image") case Image extends FormatRule(FormatRule.Word("image"))
  @named("footnote") case Footnote extends FormatRule(FormatRule.Word("footnote"))
  @named("heading-syntax") case HeadingSyntax extends FormatRule(FormatRule.Word("heading-syntax"))
  @named("setext-heading") case SetextHeading extends FormatRule(FormatRule.Word("setext-heading"))
  @named("heading-level") case HeadingLevel extends FormatRule(FormatRule.Word("heading-level"))
  @named("duplicate-heading") case DuplicateHeading extends FormatRule(FormatRule.Word("duplicate-heading"))
  @named("sources-cited-section") case SourcesCitedSection extends FormatRule(FormatRule.Word("sources-cited-section"))
  @named("list-glued") case ListGlued extends FormatRule(FormatRule.Word("list-glued"))
  @named("list-markers") case ListMarkers extends FormatRule(FormatRule.Word("list-markers"))

object FormatRule:
  type Word = Word.T
  object Word extends Newtype[String, Pure]

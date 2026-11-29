package com.histmersion
package api.catalogue
import com.histmersion.util.json.JsonCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.Schema
import com.histmersion.api.Plural
import com.histmersion.api.given
import com.histmersion.api.json.NewtypeCodecs.given
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.RefinedType
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final case class ArticleEventLead(
    eventId: Event.Id,
    label: ArticleEventLead.Label,
    kind: ArticleEventLead.Kind,
    years: ArticleEventLead.Years,
    size: Option[ArticleEventLead.Size],
    findingsNear: ArticleEventLead.FindingsNear,
    provider: ArticleEventLead.Provider
) derives JsonCodec,
      KindlingsSchema,
      api.json.Schema
object ArticleEventLead:
  type Body = Body.T
  object Body extends Newtype[String, Pure]
  type Markdown = Markdown.T
  object Markdown extends Newtype[String, Pure]

  export CatalogRecord.{Kind, Label}
  type Years = Years.T
  object Years extends Newtype[String, Pure]
  type Size = Size.T
  object Size extends Newtype[String, Pure]
  type FindingsNear = FindingsNear.T
  object FindingsNear extends Newtype[Int, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): FindingsNear = FindingsNear(s"$wire".toInt)
  export CatalogRecord.Provider

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def mentioned(body: Body, names: List[EventEntry.Names]): Boolean =
    val b = (body).value.toLowerCase(java.util.Locale.ROOT)
    (names.map((_).value.trim.toLowerCase(java.util.Locale.ROOT)).filter(_.length >= 4).exists(b.contains))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def markdown(leads: List[ArticleEventLead]): Markdown =
    if leads.isEmpty then Markdown("")
    else
      Markdown(
        ("### Catalogue events in this article's period and region that it never names" :: "" ::
          leads.map { l =>
            s"- ${l.label} (`${l.eventId}`, ${l.kind}${l.size.fold("")(s => s", $s")}, ${l.years}) — " +
              s"${Plural.count(Plural.CountN(l.findingsNear.value.toLong), Plural.Noun.Singular("finding"))} of the filter's sources near it; from ${l.provider} (a lead, not evidence)"
          }).mkString("\n")
      )

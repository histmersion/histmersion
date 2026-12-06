package com.histmersion.domain.library.page

import com.histmersion.api.kernel.Html
import com.histmersion.api.library.sources.Source as WireSource
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.text.Show
import com.histmersion.kernel.boundary.text.Show.shown
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale
import java.util.regex.Matcher
import scala.util.matching.Regex

enum Linked derives CanEqual:
  case ToSource(source: WireSource.Detail)
  case ToArticle(slug: Linked.Slug, title: Linked.Title)

object Linked:
  type Target = Target.T
  object Target extends Newtype[String, Pure]:
    private[page] def of(text: String): Target = carry(text)

  type Slug = Slug.T
  object Slug extends Newtype[String, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  final case class Lookup(found: Map[Target, Linked])

  object Lookup:
    def none: Lookup = Lookup(Map.empty)

  def targets[T: Show](texts: Vector[T]): Vector[Target] =
    texts
      .flatMap(text =>
        link.findAllMatchIn(text.shown).filterNot(embedded).flatMap(found => written(found).flatMap(target))
      )
      .distinct

  private def slugShape: Regex = """^[a-z0-9][a-z0-9_.-]*$""".r

  private def link: Regex = """(!?)\\?\[\\?\[([^\[\]\n]+?)\\?\]\\?\]""".r

  private def embedded(found: Regex.Match): Boolean = Option(found.group(1)).exists(_.nonEmpty)

  private def written(found: Regex.Match): Option[String] = Option(found.group(2))

  private def target(raw: String): Option[Target] =
    val written = raw.takeWhile(_ != '|').takeWhile(_ != '#').trim.toLowerCase(Locale.ROOT)
    Option.when(written.nonEmpty && slugShape.matches(written))(Target.of(written))

  private[page] def rewritten(markdown: String, lookup: Lookup): String =
    link.replaceAllIn(
      markdown,
      found =>
        val replaced = for
          raw <- written(found)
          if !embedded(found)
          (named, explicit) = raw.indexOf('|') match
            case -1    => (raw, None)
            case split => (raw.take(split), Some(raw.drop(split + 1).trim))
          to <- target(named)
        yield anchor(lookup.found.get(to), own = explicit.filter(_.nonEmpty), named = named)
        Matcher.quoteReplacement(replaced.fold(found.matched)(_.markup))
    )

  private def anchor(linked: Option[Linked], own: Option[String], named: String): Html = linked match
    case Some(ToSource(source)) =>
      SourcePage.sourceLink(source, SourcePage.Label.of(own.getOrElse(SourcePage.readable(source).shown)))
    case Some(ToArticle(slug, title)) =>
      SourcePage.articleLink(slug, SourcePage.Label.of(own.getOrElse(title.shown)))
    case None =>
      SourcePage.dangling(SourcePage.Label.of(own.getOrElse(SourcePage.displayed(named.takeWhile(_ != '#').trim))))

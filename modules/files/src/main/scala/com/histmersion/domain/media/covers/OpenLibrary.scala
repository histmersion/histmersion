package com.histmersion
package domain.media.covers

import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.library.Isbn
import com.histmersion.lint.{tolerated, LintRule}

object OpenLibrary:
  type BaseUrl = BaseUrl.T
  object BaseUrl extends Newtype[String, Pure]
  type CoverSize = CoverSize.T
  object CoverSize extends Newtype[String, Pure]
  type CoverUrl = CoverUrl.T
  object CoverUrl extends Newtype[String, Pure]
  type Oclc = Oclc.T
  object Oclc extends Newtype[String, Pure]
  type PageUrl = PageUrl.T
  object PageUrl extends Newtype[String, Pure]

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def isbn(raw: Isbn): Option[Isbn] =
    val s = raw.value.trim.toUpperCase(Locale.ROOT).filter(c => c.isDigit || c == 'X')
    Option(s)
      .filter(x => (x.length == 10 && x.init.forall(_.isDigit)) || (x.length == 13 && x.forall(_.isDigit)))
      .map(Isbn(_))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def oclc(raw: Oclc): Option[Oclc] =
    Option(raw.value.trim.dropWhile(!_.isDigit).takeWhile(_.isDigit).dropWhile(_ == '0'))
      .filter(_.nonEmpty)
      .map(Oclc(_))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def key(
      isbnRaw: Option[Isbn],
      oclcRaw: Option[Oclc]
  ): Option[(CoverChoice.Pick.OpenLibrary.Kind, CoverChoice.Pick.OpenLibrary.Id)] =
    isbnRaw
      .flatMap(isbn)
      .map(i => CoverChoice.Pick.OpenLibrary.Kind("isbn") -> CoverChoice.Pick.OpenLibrary.Id(i.value))
      .orElse(
        oclcRaw
          .flatMap(oclc)
          .map(o => CoverChoice.Pick.OpenLibrary.Kind("oclc") -> CoverChoice.Pick.OpenLibrary.Id(o.value))
      )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def coverUrl(
      base: BaseUrl,
      kind: CoverChoice.Pick.OpenLibrary.Kind,
      id: CoverChoice.Pick.OpenLibrary.Id,
      size: CoverSize
  ): CoverUrl =
    CoverUrl(
      s"${base.value.stripSuffix("/")}/b/${kind.value}/${URLEncoder.encode(id.value, UTF_8)}-${size.value.trim.toUpperCase(Locale.ROOT).take(1)}.jpg?default=false"
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def pageUrl(base: BaseUrl, kind: CoverChoice.Pick.OpenLibrary.Kind, id: CoverChoice.Pick.OpenLibrary.Id): PageUrl =
    if kind.value == "isbn" then PageUrl(s"${base.value.stripSuffix("/")}/isbn/${id.value}")
    else PageUrl(s"${base.value.stripSuffix("/")}/search?q=oclc%3A${URLEncoder.encode(id.value, UTF_8)}")

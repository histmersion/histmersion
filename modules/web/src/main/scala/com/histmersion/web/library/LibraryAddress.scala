package com.histmersion
package web.library

import com.histmersion.api.personal.ItemKey
import com.histmersion.web.{LibrarySection, Pages, Route}

import scala.scalajs.js
import scala.util.control.NonFatal
import com.histmersion.lint.{tolerated, LintRule}

object LibraryAddress:
  private val Key = "item"
  private val ShelfKey = "shelf"

  private def param(search: String, name: String): Option[String] =
    search
      .stripPrefix("?")
      .split('&')
      .toList
      .map(_.split("=", 2).toList)
      .collectFirst { case List(`name`, v) => decode(v) }
      .map(_.trim)
      .filter(_.nonEmpty)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def item(search: Pages.UrlQuery): Option[ItemKey] = param(search.value, Key).map(ItemKey(_))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def shelf(search: Pages.UrlQuery): Shelf =
    param(search.value, ShelfKey).flatMap(s => Shelf.parse(Shelf.Wire(s))).getOrElse(Shelf.Everything)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def search(item: Option[ItemKey], shelf: Shelf = Shelf.Everything): Pages.UrlQuery =
    val parts = Option.when(shelf != Shelf.Everything)(s"$ShelfKey=${shelf.wire.value}").toList ++
      item.map(_.value.trim).filter(_.nonEmpty).map(i => s"$Key=${js.URIUtils.encodeURIComponent(i)}").toList
    Pages.UrlQuery(if parts.isEmpty then "" else parts.mkString("?", "&", ""))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def href(section: LibrarySection, item: Option[ItemKey], shelf: Shelf = Shelf.Everything): String =
    Route.Library(section).path + search(item, shelf).value

  private def decode(v: String): String =
    try js.URIUtils.decodeURIComponent(v.replace('+', ' '))
    catch case NonFatal(_) => v

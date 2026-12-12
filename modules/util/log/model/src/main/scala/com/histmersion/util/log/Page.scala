package com.histmersion
package util.log

final case class Page(events: Vector[Event], next: Option[Query.Cursor], origin: Page.Origin) derives CanEqual:
  def oldestFirst: Page = Page(events = events.reverse, next = next, origin = origin)

object Page:
  enum Origin derives CanEqual:
    case Database, File

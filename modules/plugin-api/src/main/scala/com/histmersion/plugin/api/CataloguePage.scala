package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class CataloguePage(events: Vector[CatalogueEvent], next: Option[CataloguePage.Next] = None) derives CanEqual

object CataloguePage:
  type Next = Next.T
  object Next extends Plugin.Value[String]

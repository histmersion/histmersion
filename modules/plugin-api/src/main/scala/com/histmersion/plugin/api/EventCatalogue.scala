package com.histmersion
package plugin.api

import scala.language.experimental.safe

trait EventCatalogue:
  def title: EventCatalogue.Title
  def licence: Licence
  def citation: EventCatalogue.Citation
  def home: EventCatalogue.Home
  def requestIntervalMs: EventCatalogue.RequestIntervalMs = EventCatalogue.RequestIntervalMs(1000)
  def floorYear: Option[Year] = None
  def parts(query: CatalogueQuery): Vector[EventCatalogue.ReadPart]
  def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Plugin.Failure, CataloguePage]
  def everyPartEachImport: EventCatalogue.EveryPartEachImport = EventCatalogue.EveryPartEachImport(literal = false)
  def reread(stored: CatalogueEvent): Option[CatalogueEvent] = None

object EventCatalogue:
  type Title = Title.T
  object Title extends Plugin.Value[String]
  type Citation = Citation.T
  object Citation extends Plugin.Value[String]
  type Home = Home.T
  object Home extends Plugin.Value[String]
  type RequestIntervalMs = RequestIntervalMs.T
  object RequestIntervalMs extends Plugin.Value[Int]
  type ReadPart = ReadPart.T
  object ReadPart extends Plugin.Value[String]
  type EveryPartEachImport = EveryPartEachImport.T
  object EveryPartEachImport extends Plugin.Value[Boolean]

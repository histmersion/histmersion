package com.histmersion
package plugin.api

import scala.language.experimental.safe

trait GazetteerSource:
  def title: GazetteerSource.Title
  def description: GazetteerSource.Description = GazetteerSource.Description("")
  def rights: GazetteerRights
  def fetch(http: Http^): Either[Plugin.Failure, Vector[GazetteerPlace]]

object GazetteerSource:
  type Title = Title.T
  object Title extends Plugin.Value[String]
  type Description = Description.T
  object Description extends Plugin.Value[String]

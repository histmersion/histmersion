package com.histmersion
package plugin.api

import scala.caps.SharedCapability
import scala.language.experimental.safe

/** One extension point of the host. An addition is staged: it takes effect only when the plugin's [[Plugin.register]]
  * answers `Right`. An id another plugin already added in this generation is refused as `Invalid`.
  */
trait Registry[A] extends SharedCapability:
  val scope: Plugin.Generation^
  def add(id: Registry.Id, contribution: A^{scope}): Either[Plugin.Failure, Unit]

object Registry:
  type Id = Id.T
  object Id extends Plugin.Value[String]

package com.histmersion.plugin.api

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

/** One extension point of the host. An addition is staged: it takes effect only when the plugin's [[Plugin.register]]
  * answers `Right`. An id another plugin already added in this generation is refused as `Invalid`.
  */
trait Registry[A]:
  def add(id: Registry.Id, contribution: A): Either[Plugin.Failure, Unit]

object Registry:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

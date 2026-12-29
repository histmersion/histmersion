package com.histmersion
package util.plugins.stored

import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import util.plugins.LinkedPlugins

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import io.scalaland.chimney.dsl.*

final private[plugins] case class RelinkRow(
    spiVersion: LinkedPlugins.SpiVersion,
    mode: RelinkRow.Mode,
    jars: Vector[RelinkRow.Jar],
    dependencies: Option[Vector[RelinkRow.Dependency]],
    kit: Option[LinkedPlugins.Kit],
    linkedAt: Option[LinkedPlugins.LinkedAt]
) derives KindlingsJsonValueCodec:
  def model: LinkedPlugins.Recorded =
    this
      .into[LinkedPlugins.Recorded]
      .withFieldComputedFrom(_.jars.everyItem)(_.jars.everyItem.plugins, _.plugins.getOrElse(Vector.empty))
      .withFieldComputed(
        _.dependencies,
        _.dependencies.getOrElse(Vector.empty).transformInto[Vector[LinkedPlugins.Dependency]]
      )
      .transform

private[plugins] object RelinkRow:
  enum Mode derives CanEqual, KindlingsJsonValueCodec:
    @named("native") case Native
    @named("jvm") case Jvm

  final case class Jar(
      file: LinkedPlugins.File,
      sha256: LinkedPlugins.Sha256,
      plugins: Option[Vector[LinkedPlugins.Id]]
  ) derives KindlingsJsonValueCodec

  final case class Dependency(file: LinkedPlugins.File, sha256: LinkedPlugins.Sha256) derives KindlingsJsonValueCodec

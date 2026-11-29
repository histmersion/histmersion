package com.histmersion
package domain.catalogue.maptiles

import io.github.iltotore.iron.constraint.any.Pure

final case class UndatedBuild(
    version: UndatedBuild.Version,
    perSide: UndatedBuild.PerSide,
    maxZoom: UndatedBuild.MaxZoom
):
  def answers(
      current: UndatedBuild.Version,
      wantedPerSide: UndatedBuild.PerSide,
      wantedMaxZoom: UndatedBuild.MaxZoom
  ): Boolean =
    version == current && perSide == wantedPerSide && maxZoom >= wantedMaxZoom

object UndatedBuild:

  type Version = Version.T
  object Version extends Newtype[Long, Pure]
  type PerSide = PerSide.T
  object PerSide extends Newtype[Int, Pure]
  type MaxZoom = MaxZoom.T
  object MaxZoom extends Newtype[Int, Pure]

package com.histmersion
package web.map

import org.scalajs.dom

import scala.scalajs.js
import com.histmersion.api.basemap.Basemap
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9PrefixRole, "pending G9 (namespaces, not prefixes)")
enum BaseMapSpec:
  case Blank

  case Vector(
      style: VectorStyle,
      status: Basemap.Status,
      lang: BaseMapSpec.Vector.Lang,
      names: BaseMapSpec.Vector.Names,
      contours: BaseMapSpec.Vector.Contours,
      seaDepth: BaseMapSpec.Vector.SeaDepth,
      reduced: BaseMapSpec.Vector.Reduced = BaseMapSpec.Vector.Reduced.Full
  )

  case Raster(
      template: BaseMapSpec.Raster.Template,
      maxZoom: BaseMapSpec.Raster.MaxZoom,
      attribution: BaseMapSpec.Raster.Attribution,
      dark: BaseMapSpec.Raster.Dark = BaseMapSpec.Raster.Dark.Light,
      opacity: BaseMapSpec.Raster.Opacity = BaseMapSpec.Raster.Opacity(0.85)
  )

object BaseMapSpec:
  object Vector:
    type Lang = Lang.T
    object Lang extends Newtype[String, Pure]
    enum Names derives CanEqual:
      case Shown, Hidden
    object Names:
      extension (names: Names) def shown: Boolean = names == Shown
    enum Contours derives CanEqual:
      case Shown, Hidden
    object Contours:
      extension (contours: Contours) def shown: Boolean = contours == Shown
    enum SeaDepth derives CanEqual:
      case Shown, Hidden
    object SeaDepth:
      extension (seaDepth: SeaDepth) def shown: Boolean = seaDepth == Shown
    enum Reduced derives CanEqual:
      case Reduced, Full
    object Reduced:
      extension (reduced: Reduced) def reduced: Boolean = reduced == Reduced
  object Raster:
    export api.basemap.BasemapApi.TileTemplate as Template
    type MaxZoom = MaxZoom.T
    object MaxZoom extends Newtype[Int, Pure]
    type Attribution = Attribution.T
    object Attribution extends Newtype[String, Pure]
    enum Dark derives CanEqual:
      case Dark, Light
    object Dark:
      extension (dark: Dark) def dark: Boolean = dark == Dark
    type Opacity = Opacity.T
    object Opacity extends Newtype[Double, Pure]

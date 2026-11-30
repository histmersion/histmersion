package com.histmersion
package web.map
import com.histmersion.util.problem.{Legacy, Problem}

import org.scalajs.dom

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class Capabilities(
    webgl: Capabilities.Webgl,
    software: Capabilities.Software,
    renderer: Capabilities.Renderer,
    webgl2: Capabilities.Webgl2 = Capabilities.Webgl2.Supported
)

object Capabilities:
  enum Webgl derives CanEqual:
    case Supported, Unsupported
  object Webgl:
    extension (webgl: Webgl) def supported: Boolean = webgl == Supported
  enum Software derives CanEqual:
    case Software, Hardware
  object Software:
    extension (software: Software) def software: Boolean = software == Software
  type Renderer = Renderer.T
  object Renderer extends Newtype[String, Pure]
  enum Webgl2 derives CanEqual:
    case Supported, Unsupported
  object Webgl2:
    extension (webgl2: Webgl2) def supported: Boolean = webgl2 == Supported

  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def withoutWebgl2(c: Capabilities): Option[Problem] =
    if !c.webgl.supported then
      Some(
        Problem.Unclassified(
          Legacy.Text("this browser draws no WebGL (it is turned off, or its graphics driver is blocked)")
        )
      )
    else if !c.webgl2.supported then
      Some(Problem.Unclassified(Legacy.Text("this browser draws WebGL 1 only, not WebGL 2")))
    else None

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def genericRenderer(renderer: Renderer): Boolean =
    val r = renderer.value.trim.toLowerCase(java.util.Locale.ROOT)
    r.isEmpty || r == "webkit webgl" || r == "webgl" || r.startsWith("mozilla")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def isSoftware(renderer: Renderer): Boolean =
    val r = renderer.value.toLowerCase(java.util.Locale.ROOT)
    List("swiftshader", "llvmpipe", "softpipe", "software", "basic render", "mesa offscreen", "lavapipe").exists(
      r.contains
    )

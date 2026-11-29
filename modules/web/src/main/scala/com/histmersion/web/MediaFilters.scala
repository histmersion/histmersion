package com.histmersion
package web
import com.histmersion.util.problem.{Legacy, Problem}

import com.raquo.laminar.api.L.*
import com.histmersion.web.map.*
import org.scalajs.dom

import scala.scalajs.js
import com.histmersion.api.media.MediaCount
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object MediaFilters:
  type ChoiceLabel = ChoiceLabel.T
  object ChoiceLabel extends Newtype[String, Pure]
  type FieldName = FieldName.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object FieldName extends Newtype[String, Pure]

  val providers: Var[List[MediaCount]] = Var(Nil)
  val licences: Var[List[MediaCount]] = Var(Nil)
  private var asked = false

  @tolerated(LintRule.RawRequest, "pending G107 (requests through the one Request type)")
  private def ask(): Unit =
    if !asked then
      asked = true
      ApiClient
        .mediaFacets()
        .foreach { f =>
          providers.set(f.providers)
          licences.set(f.licences)
        }(using scala.scalajs.concurrent.JSExecutionContext.Implicits.queue)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def options(
      counts: List[MediaCount],
      chosen: Option[MediaCount.Key],
      label: MediaCount.Key => ChoiceLabel
  ): List[(MediaCount.Key, ChoiceLabel)] =
    val listed = counts.map(c => c.key -> ChoiceLabel(s"${label(c.key)} (${c.n})"))
    val kept = chosen.filterNot(c => counts.exists(_.key == c)).map(c => c -> label(c)).toList
    (MediaCount.Key("") -> ChoiceLabel("all")) :: (listed ++ kept)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def select(
      name: FieldName,
      field: Field[Option[String]],
      counts: Signal[List[MediaCount]],
      label: MediaCount.Key => ChoiceLabel,
      disabled: Signal[Boolean] = Val(false),
      why: Problem = Problem.Unclassified(Legacy.Text(""))
  ): HtmlElement =
    IconSelect(
      IconSelect.Name(s"media $name"),
      field,
      counts.combineWith(field.signal).map { (cs, chosen) =>
        options(cs, chosen.map(MediaCount.Key(_)), label).map((v, t) =>
          IconSelect.Opt(
            IconSelect.Opt.Value(v.value),
            IconSelect.Opt.Label(t.value),
            if v.value.isEmpty then LayerFilters.layerIcon(PointKinds.Media)
            else LayerFilters.badge(Shape.Photo, Glyphs.BadgeName(CardIcons.Media))
          )
        )
      },
      disabled,
      why
    ).amend(onMountCallback(_ => ask()))

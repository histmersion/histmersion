package com.histmersion
package web.graph

import api.kernel.style.Token
import api.library.Citekey
import api.library.citations.Graph
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.kernel.map.ScreenPoint

import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.{window, Element}

import scala.math.{cos, hypot, sin, Pi}

final case class CitationLayout(root: Citekey, nodes: Vector[CitationLayout.Node], links: Vector[Graph.Link]):
  def step(settings: CitationLayout.Settings, pinned: Set[Citekey]): CitationLayout =
    val changed = nodes.map { node =>
      if node.source.id == root || pinned.contains(node.source.id) then node
      else
        val repulsion = nodes.filterNot(_.source.id == node.source.id).map { other =>
          val dx = node.at.x.number - other.at.x.number
          val dy = node.at.y.number - other.at.y.number
          val distance = hypot(dx, dy).max(1.0)
          val force = settings(CitationLayout.Parameter.Repulsion) / (distance * distance)
          ScreenPoint.at(x = dx / distance * force, y = dy / distance * force)
        }
        val springs =
          links.filter(link => link.source == node.source.id || link.target == node.source.id).flatMap { link =>
            nodes.find(_.source.id == (if link.source == node.source.id then link.target else link.source)).map {
              other =>
                val dx = other.at.x.number - node.at.x.number
                val dy = other.at.y.number - node.at.y.number
                val distance = hypot(dx, dy).max(1.0)
                val force =
                  settings(CitationLayout.Parameter.Spring) * (distance - settings(CitationLayout.Parameter.RestLength))
                ScreenPoint.at(x = dx / distance * force, y = dy / distance * force)
            }
          }
        val forces = repulsion ++ springs
        val damping = settings(CitationLayout.Parameter.Damping).max(0).min(1)
        val centering = settings(CitationLayout.Parameter.Centering)
        val limit = settings(CitationLayout.Parameter.MaxStep).max(0)
        def speed(previous: Double, force: Double, position: Double): Double =
          ((previous + force - position * centering) * damping).max(-limit).min(limit)
        val velocity = ScreenPoint.at(
          x = speed(previous = node.velocity.x.number, force = forces.map(_.x.number).sum, position = node.at.x.number),
          y = speed(previous = node.velocity.y.number, force = forces.map(_.y.number).sum, position = node.at.y.number)
        )
        CitationLayout.Node(node.source, at = node.at.shifted(velocity), velocity = velocity)
    }
    CitationLayout(root, changed, links)

  def moved(id: Citekey, at: ScreenPoint): CitationLayout =
    CitationLayout(
      root,
      nodes.map(node =>
        if node.source.id == id && id != root then
          CitationLayout.Node(node.source, at = at, velocity = ScreenPoint.at(x = 0, y = 0))
        else node
      ),
      links
    )

object CitationLayout:
  final case class Node(source: Graph.Node, at: ScreenPoint, velocity: ScreenPoint)

  enum Parameter(val token: Token) derives CanEqual:
    case Repulsion extends Parameter(Token.GraphRepulsion)
    case Spring extends Parameter(Token.GraphSpring)
    case RestLength extends Parameter(Token.GraphRestLength)
    case Damping extends Parameter(Token.GraphDamping)
    case Centering extends Parameter(Token.GraphCentering)
    case MaxStep extends Parameter(Token.GraphMaxStep)
    case Ticks extends Parameter(Token.GraphTicks)
    case Radius extends Parameter(Token.GraphRadius)
    case RootRadius extends Parameter(Token.GraphRootRadius)
    case LabelLimit extends Parameter(Token.GraphLabelLimit)
    case LabelOffset extends Parameter(Token.GraphLabelOffset)
    case WheelScale extends Parameter(Token.GraphWheelScale)
    case ZoomMin extends Parameter(Token.GraphZoomMin)
    case ZoomMax extends Parameter(Token.GraphZoomMax)

  type Value = Value.T
  object Value extends Newtype[Double, Pure]:
    def of(number: Double): Value = carry(number)
    extension (value: Value) def number: Double = unwrap(value)

  final case class Settings(values: Map[Parameter, Value]):
    def apply(parameter: Parameter): Double = values.get(parameter).fold(0.0)(_.number)

  object Settings:
    def read(element: Element): Settings = Settings(Parameter.values.toVector.flatMap { parameter =>
      summon[DomValue[Value]]
        .read(window.getComputedStyle(element).getPropertyValue(s"--${parameter.token.name}").trim)
        .toOption
        .filter(_.number.isFinite)
        .map(parameter -> _)
    }.toMap)

  def start(graph: Graph, settings: Settings): CitationLayout =
    val unique = graph.nodes.distinctBy(_.id).sortBy(node => summon[DomValue[Citekey]].write(node.id))
    val known = unique.map(_.id).toSet
    val nodes = unique.zipWithIndex.map { (node, index) =>
      val angle = 2 * Pi * index / unique.size.max(1)
      val radius = if node.id == graph.root then 0.0 else settings(Parameter.RestLength)
      Node(
        node,
        at = ScreenPoint.at(x = radius * cos(angle), y = radius * sin(angle)),
        velocity = ScreenPoint.at(x = 0, y = 0)
      )
    }
    CitationLayout(
      graph.root,
      nodes,
      graph.links
        .filter(link => known.contains(link.source) && known.contains(link.target) && link.source != link.target)
        .distinct
    )

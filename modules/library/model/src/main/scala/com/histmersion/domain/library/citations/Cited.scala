package com.histmersion.domain.library.citations

import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Cited(citekey: Citekey, title: Source.Title, year: Option[Year], status: Source.Status)

object Cited:
  def of(source: Source): Cited =
    Cited(citekey = source.citekey, title = source.title, year = source.year, status = source.status)

  final case class Graph(root: Citekey, depth: Graph.Depth, nodes: Vector[Graph.Node], links: Vector[Graph.Link])

  object Graph:
    type Depth = Depth.T
    object Depth extends Newtype[Int, Pure]:
      private[citations] def of(steps: Int): Depth = carry(steps)

      extension (depth: Depth)
        private[citations] def steps: Int = unwrap(depth)
        def within(deepest: Depth): Depth = carry(unwrap(depth).max(0).min(unwrap(deepest).max(0)))

    final case class Node(cited: Cited, depth: Depth)

    final case class Link(from: Citekey, to: Citekey, kind: Edge.Kind)

    object Link:
      given Ordering[Link] = Ordering.by(link => (link.from, link.to, link.kind))

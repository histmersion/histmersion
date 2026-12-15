package com.histmersion
package api.library.citations

import api.kernel.time.Year
import api.library.Citekey
import api.library.sources.Source
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Graph(root: Citekey, depth: Graph.Depth, nodes: Vector[Graph.Node], links: Vector[Graph.Link])
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object Graph:
  type Depth = Depth.T
  object Depth extends Newtype[Int, Pure]

  final case class Node(
      id: Citekey,
      title: Option[Source.Title],
      year: Option[Year],
      status: Option[Source.Status],
      depth: Depth
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Link(source: Citekey, target: Citekey, kind: Edge.Kind)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

package com.histmersion
package server

import server.BodyCap.Segment

import munit.FunSuite
import sttp.shared.Identity
import sttp.tapir.{endpoint, path, paths, stringToPath, PublicEndpoint}
import sttp.tapir.server.ServerEndpoint

final class RouteShapeSuite extends FunSuite:
  private def served[I](name: String, route: PublicEndpoint[I, Unit, Unit, Any]): ServerEndpoint[Any, Identity] =
    route.name(name).serverLogicSuccess[Identity](_ => ())

  private val providers: ServerEndpoint[Any, Identity] =
    served("providers", endpoint.get.in("api" / "media" / "providers"))
  private val picture: ServerEndpoint[Any, Identity] =
    served("picture", endpoint.get.in("api" / "media" / path[String]("id")))
  private val files: ServerEndpoint[Any, Identity] = served("files", endpoint.get.in("api" / "media").in(paths))
  private val sources: ServerEndpoint[Any, Identity] = served("sources", endpoint.get.in("api" / "sources"))

  private def names(endpoints: Vector[ServerEndpoint[Any, Identity]]): Vector[String] =
    endpoints.flatMap(_.endpoint.info.name)

  test("a route's shape names its fixed segments, its captures and its rest"):
    assertEquals(
      RouteShape.of(picture.endpoint),
      RouteShape(Vector(Segment.Fixed("api"), Segment.Fixed("media"), Segment.One))
    )
    assertEquals(
      RouteShape.of(files.endpoint),
      RouteShape(Vector(Segment.Fixed("api"), Segment.Fixed("media"), Segment.Rest))
    )

  test("a fixed segment is tried before a capture, and a capture before the rest"):
    assertEquals(
      names(RouteShape.specificFirst(Vector(files, picture, providers))),
      Vector("providers", "picture", "files")
    )

  test("routes of one shape keep their order, whatever else is sorted around them"):
    val twin: ServerEndpoint[Any, Identity] = served("twin", endpoint.post.in("api" / "media" / path[String]("id")))
    assertEquals(names(RouteShape.specificFirst(Vector(twin, sources, picture))), Vector("twin", "picture", "sources"))

  test("the order is total and agrees with itself"):
    val shapes: Vector[RouteShape] = Vector(providers, picture, files, sources).map(one => RouteShape.of(one.endpoint))
    val ordering: Ordering[RouteShape] = summon[Ordering[RouteShape]]
    shapes.foreach(shape => assertEquals(ordering.compare(shape, shape), 0))
    for
      left <- shapes
      right <- shapes
    do assertEquals(Integer.signum(ordering.compare(left, right)), -Integer.signum(ordering.compare(right, left)))

package com.histmersion.server

import com.histmersion.api.basemap.BasemapOperations
import munit.FunSuite

final class BasemapMasterRoutesSuite extends FunSuite:
  test("the basemap requests replay master's registry oracle verbatim"):
    val input = getClass.getResourceAsStream("/oracle/basemap/master-routes.txt")
    val master = try String(input.readAllBytes(), "UTF-8").linesIterator.toVector
    finally input.close()
    val expected = master.map(_.stripPrefix("route\t").split(" -> ").head)
    val actual = Vector(
      BasemapOperations.operation(BasemapOperations.Status).endpoint.show,
      BasemapOperations.operation(BasemapOperations.Fetch).endpoint.show,
      BasemapOperations.operation(BasemapOperations.Remove).endpoint.show,
      BasemapOperations.operation(BasemapOperations.Tile).endpoint.show
    ).map(_.split(" -> ").head)
    assertEquals(actual, expected)

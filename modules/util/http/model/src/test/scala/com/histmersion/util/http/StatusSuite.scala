package com.histmersion.util.http

import munit.FunSuite

final class StatusSuite extends FunSuite:
  test("a status belongs to the family of its hundreds"):
    assertEquals(Status(101).family, Status.Family.Informational)
    assertEquals(Status(204).family, Status.Family.Success)
    assertEquals(Status(308).family, Status.Family.Redirection)
    assertEquals(Status(429).family, Status.Family.ClientError)
    assertEquals(Status(503).family, Status.Family.ServerError)

  test("header names compare without case"):
    assertEquals(Header.Name("Content-Type").sameAs(Header.Name("content-type")), Header.Match.Same)
    assertEquals(Header.Name("Content-Type").sameAs(Header.Name("Content-Length")), Header.Match.Different)

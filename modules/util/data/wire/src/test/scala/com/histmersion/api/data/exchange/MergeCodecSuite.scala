package com.histmersion
package api.data.exchange

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import munit.FunSuite

final class MergeCodecSuite extends FunSuite:
  private def minimal: String =
    """{"bundle":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}"""

  test("a minimal plan request keeps absent decisions distinct from provided selections"):
    val request = readFromString[Merge.Plan.Request](minimal)
    assertEquals(
      request,
      Merge.Plan.Request(
        Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
        resolutions = None,
        resolutionFile = None,
        resolve = None,
        editions = None,
        all = None
      )
    )
    assertEquals(readFromString[Merge.Plan.Request](writeToString(request)), request)

  test("plan writes refuse unexpected keys at the root and throughout resolution selections"):
    Vector(
      minimal.dropRight(1) + ",\"unexpected\":1}",
      minimal.dropRight(1) + """, "resolutions":{"resolve":[],"policy":{},"unexpected":1}}""",
      minimal.dropRight(1) + """, "resolutions":{"resolve":[],"policy":{"unexpected":1}}}""",
      minimal.dropRight(
        1
      ) + """, "resolutions":{"resolve":[{"issue":"S-one","decision":"keep-left","unexpected":1}],"policy":{}}}"""
    ).foreach { json =>
      val error = intercept[JsonReaderException](readFromString[Merge.Plan.Request](json))
      assert(error.getMessage.contains("unexpected"), error.getMessage)
    }

  test("a session change requires its revision and resolution fields to be recognized"):
    val valid = """{"resolutions":{"resolve":[],"policy":{}}}"""
    val change = readFromString[Merge.Session.Change](valid)
    assertEquals(change.expected, None)
    assertEquals(change.resolutions.resolve, Vector.empty)
    val _ =
      intercept[JsonReaderException](readFromString[Merge.Session.Change](valid.dropRight(1) + ",\"revisionTypo\":1}"))
    val _ = intercept[JsonReaderException](readFromString[Merge.Session.Change]("""{"resolutions":{"policy":{}}}"""))

  test("sessions retain replacement text, policy, identity and microsecond revisions on both wire platforms"):
    val json =
      """{"bundle":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","resolutions":{"resolve":[{"issue":"O-one","decision":"file:ę/part.md","text":"ę😀\n\n"}],"policy":{"editions":"separate"},"bundle":"00000000-0000-0000-0000-000000000007"},"updatedAt":"2026-12-15T12:13:14.123456Z"}"""
    val session = readFromString[Merge.Session](json)
    assertEquals(session.resolutions.policy.editions, Some(Merge.Editions.Separate))
    assertEquals(readFromString[Merge.Session](writeToString(session)), session)

  test("merge vocabularies retain their public spellings"):
    assertEquals(writeToString(Merge.Editions.Merge), "\"merge\"")
    assertEquals(writeToString(Merge.Issue.Kind.ChangedBothSides), "\"changed-both-sides\"")
    assertEquals(writeToString(Merge.Issue.Entity.ArticleVersion), "\"article-version\"")
    assertEquals(writeToString(Merge.Issue.Alternative.KeepRight), "\"keep-right\"")
    assertEquals(writeToString(Merge.Issue.Severity.Default), "\"default\"")
    assertEquals(writeToString(Merge.Issue.DecidedBy.Remembered), "\"remembered\"")
    assertEquals(writeToString(Merge.Plan.Method.StrongKey), "\"strongkey\"")
    assertEquals(writeToString(Merge.Plan.Outcome.AutoMerge), "\"auto-merge\"")

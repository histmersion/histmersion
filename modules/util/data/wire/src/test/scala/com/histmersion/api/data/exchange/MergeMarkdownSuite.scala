package com.histmersion
package api.data.exchange

import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite

final class MergeMarkdownSuite extends FunSuite:
  test("an issue offers its choices beside full evidence, dependencies and comparison"):
    val value = readFromString[Merge.Issue](
      """{"id":"S-one","kind":"body-differs","severity":"blocking","entity":"source","title":"Bodies differ","left":{"uid":"00000000-0000-0000-0000-000000000001","label":"here","lines":["one","ę😀"]},"right":{"uid":"00000000-0000-0000-0000-000000000002","label":"there","lines":["other"]},"why":["Evidence retained"],"options":["keep-right","keep-left"],"suggested":"keep-left","condition":{"issue":"S-parent","when":"both"},"decision":"keep-right","decidedBy":"resolution","detail":{"fields":[{"field":"body","left":"one","right":"other"}]}}"""
    )
    val text = MergeMarkdown.issue(value).shown
    Vector(
      "keep-right | keep-left",
      "**conditional:** `S-parent` = both",
      "one\nę😀",
      "other",
      "Evidence retained",
      "**by:** resolution",
      "\"field\":\"body\""
    ).foreach(expected => assert(text.contains(expected), text))

  test("session rendering keeps replacement text and policy with the revision"):
    val value = readFromString[Merge.Session](
      """{"bundle":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","resolutions":{"resolve":[{"issue":"O-one","decision":"file:body.md","text":"ę😀\n\n"}],"policy":{"editions":"separate"}},"updatedAt":"2026-12-15T12:13:14.123456Z"}"""
    )
    val text = MergeMarkdown.session(value).shown
    Vector("O-one", "file:body.md", "ę😀\n\n", "**editions:** separate", "2026-12-15T12:13:14.123456Z")
      .foreach(expected => assert(text.contains(expected), text))

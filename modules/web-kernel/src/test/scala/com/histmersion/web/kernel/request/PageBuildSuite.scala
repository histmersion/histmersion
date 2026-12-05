package com.histmersion.web.kernel.request

import com.histmersion.api.kernel.BuildId
import com.raquo.laminar.api.L.Owner
import munit.FunSuite

final class PageBuildSuite extends FunSuite:
  private def own: String = "0123456789abcdef0123456789abcdef"

  private def seen(build: PageBuild): () => Boolean =
    val owner = new Owner {}
    val last = build.updated.observe(using owner)
    () => last.now()

  test("the page reads its build from its script's address"):
    val build = PageBuild.of(Some(s"/web/main.js?v=$own"))
    val updated = seen(build)
    build.answered(BuildId.read(own))
    assertEquals(updated(), false)
    build.answered(BuildId.read("f" * 32))
    assertEquals(updated(), true)

  test("once another build answered, the prompt stays; a page or a server without an id compares nothing"):
    val build = PageBuild.of(Some(s"/web/main.js?x=1&v=$own&y=2"))
    val updated = seen(build)
    build.answered(BuildId.read("f" * 32))
    build.answered(BuildId.read(own))
    assertEquals(updated(), true)
    val unbuilt = PageBuild.of(Some("/web/main.js?v={{build}}"))
    val never = seen(unbuilt)
    unbuilt.answered(BuildId.read("f" * 32))
    unbuilt.answered(None)
    assertEquals(never(), false)

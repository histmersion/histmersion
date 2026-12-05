package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Files, Plugin, Processes, Registry}
import com.histmersion.util.http.Url
import munit.FunSuite

final class GrantsSuite extends FunSuite:
  private val grants = Grants(
    Vector(Url.Host("api.zq.example"), Url.Host("*.mirror.zq.example")),
    Vector(Files.Root("library-path")),
    Vector(Processes.Tool("zqdb")),
    Vector(Grants.Extension.SecretVaults)
  )

  test("a URL is reached when its host is granted; no grant, or no host, reaches nothing"):
    assertEquals(grants.reaches(Url("https://api.zq.example/works")), Url.Coverage.Within)
    assertEquals(grants.reaches(Url("https://eu.mirror.zq.example/a")), Url.Coverage.Within)
    assertEquals(grants.reaches(Url("https://zq.example/")), Url.Coverage.Outside)
    assertEquals(grants.reaches(Url("relative/path")), Url.Coverage.Outside)
    assertEquals(Grants.none.reaches(Url("https://api.zq.example/")), Url.Coverage.Outside)

  test("a root, a tool and an extension are lent only when the manifest names them"):
    assertEquals(grants.opens(Files.Root("library-path")), Grants.Lent.Granted)
    assertEquals(grants.opens(Files.Root("home")), Grants.Lent.Withheld)
    assertEquals(grants.runs(Processes.Tool("zqdb")), Grants.Lent.Granted)
    assertEquals(grants.runs(Processes.Tool("sh")), Grants.Lent.Withheld)
    assertEquals(grants.admits(Grants.Extension.SecretVaults), Grants.Lent.Granted)
    assertEquals(Grants.none.admits(Grants.Extension.SecretVaults), Grants.Lent.Withheld)

  test("a withheld registry refuses every addition as Ungranted"):
    assertEquals(
      Withheld[String]().add(Registry.Id("zq"), "anything"),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )

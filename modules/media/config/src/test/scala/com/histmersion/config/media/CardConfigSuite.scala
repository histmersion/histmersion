package com.histmersion
package config.media

import domain.catalogue.places.PictureEquivalentsService
import domain.kernel.paging.Paging

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class CardConfigSuite extends FunSuite:
  private def defaults = ConfigFactory.parseResources("reference.conf").resolve()

  test("card settings retain master's same-site distance and four-picture budget"):
    assertEquals(
      CardConfig.settings(defaults).fold(problem => fail(problem.toString), identity),
      CardConfig(PictureEquivalentsService.Kilometres(3.0), Paging.Size(4))
    )

  test("card settings decode changed values and reject budgets outside the page-size bounds"):
    val changed =
      ConfigFactory.parseString("histmersion.media { same-site-km = 1.5, card-pictures = 8 }").withFallback(defaults)
    assertEquals(
      CardConfig.settings(changed).toOption.get,
      CardConfig(PictureEquivalentsService.Kilometres(1.5), Paging.Size(8))
    )
    Vector(0, 1001).foreach { budget =>
      val invalid = ConfigFactory.parseString(s"histmersion.media.card-pictures = $budget").withFallback(defaults)
      assert(CardConfig.settings(invalid).left.toOption.exists(_.toString.contains("card-pictures")))
    }

package com.histmersion
package util.plugins

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector
import util.plugins.stored.RelinkRow
import util.storage.{Content, Files, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.scalaland.chimney.dsl.*

final class StoredRelinkRecordSuite extends RelinkRecordContract:
  def recording(recorded: Option[LinkedPlugins.Recorded]): RelinkRecord =
    val bin = Files.inMemory(Location.Install)
    recorded.foreach { value =>
      val row = value
        .into[RelinkRow]
        .withFieldComputedFrom(_.jars.everyItem)(_.jars.everyItem.plugins, jar => Some(jar.plugins))
        .withFieldComputed(
          _.dependencies,
          record => Some(record.dependencies.transformInto[Vector[RelinkRow.Dependency]])
        )
        .transform
      val _ = bin.write(StoredRelinkRecord.record, Content.utf8(writeToString(row)))
    }
    StoredRelinkRecord(bin)

  private def stored(text: String): Either[Problems, Option[LinkedPlugins]] =
    val bin = Files.inMemory(Location.Install)
    val _ = bin.write(StoredRelinkRecord.record, Content.utf8(text))
    StoredRelinkRecord(bin).linked()

  test("the bundle's record, as assembly writes it, is read with no kit, link time or dependencies"):
    assertEquals(
      stored(
        """{"digest": "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", "jars": [], "mode": "jvm", "spiVersion": 26}"""
      ),
      Right(
        Some(
          LinkedPlugins.of(
            LinkedPlugins.Recorded(
              LinkedPlugins.SpiVersion(26),
              LinkedPlugins.Mode.Jvm,
              Vector.empty,
              Vector.empty,
              None,
              None
            )
          )
        )
      )
    )

  test("a relink's record carries each jar's plugins, the dependencies, the kit and the link time"):
    val linked = stored(
      """{"digest":"ab","spiVersion":26,"mode":"native","kit":"0.9.0","linkedAt":"2026-12-29T10:00:00Z",""" +
        """"jars":[{"file":"scadu-0.5.0.jar","sha256":"22","plugins":["scadu"]},""" +
        """{"file":"oabooks-0.5.0.jar","sha256":"11","plugins":["oabooks"]}],""" +
        """"dependencies":[{"file":"org.example-xml_3-2.4.0.jar","sha256":"44"}]}"""
    )
    assertEquals(
      linked.map(_.map(set => (set.jars.map(_.file), set.jars.map(_.plugins), set.dependencies.map(_.file)))),
      Right(
        Some(
          (
            Vector(LinkedPlugins.File("oabooks-0.5.0.jar"), LinkedPlugins.File("scadu-0.5.0.jar")),
            Vector(Vector(LinkedPlugins.Id("oabooks")), Vector(LinkedPlugins.Id("scadu"))),
            Vector(LinkedPlugins.File("org.example-xml_3-2.4.0.jar"))
          )
        )
      )
    )
    assertEquals(linked.map(_.flatMap(_.kit)), Right(Some(LinkedPlugins.Kit("0.9.0"))))
    assertEquals(linked.map(_.flatMap(_.linkedAt)), Right(Some(LinkedPlugins.LinkedAt("2026-12-29T10:00:00Z"))))

  test("a record written before jars named their plugins lists none for them"):
    assertEquals(
      stored("""{"digest":"ab","spiVersion":24,"mode":"native","jars":[{"file":"hello-0.1.0.jar","sha256":"33"}]}""")
        .map(_.map(_.jars.map(_.plugins))),
      Right(Some(Vector(Vector.empty)))
    )

  test("a record that is not one is refused as unreadable"):
    Vector("", "{", """{"jars":[]}""", """{"spiVersion":26,"mode":"elsewhere","jars":[]}""").foreach(text =>
      assertEquals(stored(text), Left(NonEmptyVector.one(RelinkRecord.Problem.Unreadable)))
    )

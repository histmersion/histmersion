package com.histmersion
package util.data.mirror

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector
import util.storage.Key

import munit.FunSuite

final class MirrorSuite extends FunSuite:
  private def granted: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def indexed(mirror: Mirror, only: Vector[Export.Record] = Vector.empty) =
    mirror.index(only)(using granted)
  private val sources = Export(Export.Name("sources"), Export.Placement.InDirectory(Export.Directory("sources")))
  private val articles = Export(Export.Name("articles"), Export.Placement.ByType)

  private def port(
      owned: Export.Name,
      records: Vector[Export.Listed],
      aliases: Vector[Export.Record] = Vector.empty
  ): Mirror.Notes = new Mirror.Notes:
    def name: Export.Name = owned
    def listed: Either[Problems, Vector[Export.Listed]] = Right(records)
    def retired: Either[Problems, Vector[Export.Record]] = Right(aliases)
    def note(record: Export.Record): Either[Problems, Mirror.Text] =
      if records.exists(_.record == record) then Right(Mirror.Text("note"))
      else Left(NonEmptyVector.one(Export.Problem.Unregistered(owned)))

  private def source(name: Export.Record): Export.Listed = Export.Listed(name, None)
  private def article(name: Export.Record, kind: Export.Directory): Export.Listed = Export.Listed(name, Some(kind))

  private val mirror = Mirror(
    Vector(sources, articles),
    Vector(
      port(
        articles.name,
        Vector(
          article(Export.Record("zz_storm"), Export.Directory("concept")),
          article(Export.Record("zz_kingdom"), Export.Directory("culture"))
        )
      ),
      port(
        sources.name,
        Vector(source(Export.Record("zzalpha")), source(Export.Record("zzbeta"))),
        Vector(Export.Record("zzold"), Export.Record("zzbeta"))
      )
    )
  )

  test("every registered export places its records in registry order, owners' order within"):
    val index = indexed(mirror).fold(problems => fail(problems.toString), identity)
    assertEquals(
      index.files.map(_.path),
      Vector(
        Key("sources") / Key("zzalpha.md"),
        Key("sources") / Key("zzbeta.md"),
        Key("concept") / Key("zz_storm.md"),
        Key("culture") / Key("zz_kingdom.md")
      )
    )
    assertEquals(index.files.map(_.name).distinct, Vector(sources.name, articles.name))

  test("a full export prunes the files of known aliases that no current record still writes"):
    val index = indexed(mirror).fold(problems => fail(problems.toString), identity)
    assertEquals(index.prune, Vector(Key("sources") / Key("zzold.md")))

  test("a restricted export writes only the named records and prunes nothing"):
    val index = indexed(mirror, Vector(Export.Record("zzbeta"))).fold(problems => fail(problems.toString), identity)
    assertEquals(index.files.map(_.path), Vector(Key("sources") / Key("zzbeta.md")))
    assertEquals(index.prune, Vector.empty)

  test("a record that is no single safe file name, or a typed record without its type, refuses the index"):
    def refused(listed: Export.Listed, registered: Export = sources): Unit =
      assert(
        indexed(Mirror(Vector(registered), Vector(port(registered.name, Vector(listed))))).isLeft,
        listed
      )
    refused(source(Export.Record("../escape")))
    refused(source(Export.Record("nested/name")))
    refused(source(Export.Record(" ")))
    refused(Export.Listed(Export.Record("zz"), None), articles)
    refused(article(Export.Record("zz"), Export.Directory("../up")), articles)

  test("a note is rendered only by the owner of a registered export"):
    assertEquals(mirror.note(sources.name, Export.Record("zzalpha"))(using granted), Right(Mirror.Text("note")))
    assertEquals(
      mirror.note(Export.Name("goals"), Export.Record("zzalpha"))(using granted),
      Left(NonEmptyVector.one(Export.Problem.Unregistered(Export.Name("goals"))))
    )
    val unowned = Mirror(Vector(sources), Vector.empty)
    assert(indexed(unowned).isLeft)

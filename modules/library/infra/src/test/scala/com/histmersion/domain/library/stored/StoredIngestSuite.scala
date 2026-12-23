package com.histmersion
package domain.library.stored

import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, SystemRole, User}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.ingest.{Converter, Ingest}
import domain.library.sources.{Patch, Source}
import util.jobs.Job
import util.storage.Key

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.UUID

final class StoredIngestSuite extends FunSuite:
  private def key: Citekey = Citekey("zqs_resume")
  private def sha: Source.Sha256 = Source.Sha256("synthetic-digest")

  test("legacy ingest details stay readable without inventing a recovery identity"):
    val context = Ingest.Context(key, sha, None)
    assertEquals(StoredIngest.read(StoredIngest.write(context)), Some(context))
    assertEquals(
      StoredIngest.read(Job.Detail("""{"citekey":"zqs_resume","sha256":"synthetic-digest"}""")),
      Some(context)
    )

  test("recovery details round trip every identity, original, force and OCR quality"):
    val person = Principal.Person(Id.of[User](UUID.fromString("00000000-0000-7000-8000-000000000001")))
    for
      principal <- Vector(Principal.Local, Principal.Anonymous, person) ++ SystemRole.values.map(Principal.System(_))
      force <- Ingest.Force.values.toVector
      quality <- Converter.Quality.values.toVector
    do
      val context = Ingest.Context(
        key,
        sha,
        Some(Ingest.Item(17)),
        Some(Ingest.Resume(Key("synthetic.pdf"), force, quality, principal))
      )
      assertEquals(StoredIngest.read(StoredIngest.write(context)), Some(context))

  test("recovery details carry an upload's described metadata"):
    val described = Patch.Metadata.unchanged
      .modify(_.title)
      .setTo(Some(Source.Title("Synthetic upload")))
      .modify(_.authors)
      .setTo(Some(Vector(Source.Author("Zq Author"))))
      .modify(_.year)
      .setTo(Some(Year(-410L)))
      .modify(_.clear)
      .setTo(Set(Patch.Field.Venue))
    val context = Ingest.Context(
      key,
      sha,
      None,
      Some(
        Ingest.Resume(Key("synthetic.pdf"), Ingest.Force.Safe, Converter.Quality.Fast, Principal.Local, Some(described))
      )
    )
    assertEquals(StoredIngest.read(StoredIngest.write(context)), Some(context))

  test("partial recovery details refuse the whole record instead of falling back to legacy work"):
    Vector(
      Job.Detail("null"),
      Job.Detail("""{"citekey":"zqs_resume","sha256":"synthetic-digest","resume":{}}"""),
      Job.Detail(
        """{"citekey":"zqs_resume","sha256":"synthetic-digest","resume":{"original":"synthetic.pdf","force":"Safe","quality":"Fast","principal":{"type":"Unknown"}}}"""
      ),
      Job.Detail("not JSON")
    ).foreach(detail => assertEquals(StoredIngest.read(detail), None))

  test("a recovery detail naming a system role no longer known is refused, never read as another principal"):
    val known = Job.Detail(
      """{"citekey":"zqs_resume","sha256":"synthetic-digest","resume":{"original":"synthetic.pdf","force":"Safe","quality":"Fast","principal":{"System":{"role":"autopilot"}}}}"""
    )
    val retired = Job.Detail(
      """{"citekey":"zqs_resume","sha256":"synthetic-digest","resume":{"original":"synthetic.pdf","force":"Safe","quality":"Fast","principal":{"System":{"role":"retired-role"}}}}"""
    )
    assertEquals(
      StoredIngest.read(known).flatMap(_.resume).map(_.principal),
      Some(Principal.System(SystemRole.Autopilot))
    )
    assertEquals(StoredIngest.read(retired), None)

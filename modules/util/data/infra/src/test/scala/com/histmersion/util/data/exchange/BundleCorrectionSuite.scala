package com.histmersion
package util.data.exchange

import domain.kernel.problem.Problems
import util.database.Schema
import util.nonempty.NonEmptyVector

import munit.FunSuite

final class BundleCorrectionSuite extends FunSuite:
  private def entry: Entry = Entry(
    Entry.Name("entities/places.ndjson"),
    Some(Kind.Place),
    Some(Schema.Table("places")),
    Vector(Entry.Step(Entry.Stage.Rows, Entry.Rank(10))),
    Vector.empty
  )
  private val line = Bundle.File.Lines(7)
  private def envelope(fields: String): Bundle.Payload =
    BundleEncoding
      .stamped(
        entry,
        Bundle.Payload.read(
          s"""{"uid":"01920000-0000-7000-8000-000000000001","origin":"01910000-0000-7000-8000-0000000000aa","updatedAt":"2026-12-13T00:00:00Z"$fields}"""
        ),
        line
      )
      .fold(problems => fail(problems.toString), identity)

  private def corrected(payload: Bundle.Payload): Either[Problems, Bundle.Corrected] =
    BundleEncoding.corrected(entry, payload, line)

  private def span(written: String): Bundle.Corrected.Bounds =
    val (start, end) = written.split("\\.\\.", -1).toVector match
      case Vector(first, last) => (first, last)
      case _                   => fail(s"$written is no span")
    Bundle.Corrected.Bounds(
      start = start.toLongOption.map(Bundle.Corrected.Stated.read),
      end = end.toLongOption.map(Bundle.Corrected.Stated.read)
    )

  test("a record whose spans are historical is kept byte for byte"):
    val payload = envelope(""","period":{"start":-500,"end":-1},"names":[{"name":"a","period":{"start":1}}]""")
    assertEquals(corrected(payload), Right(Bundle.Corrected(payload, Vector.empty)))
    val plain = envelope(""","title":"no spans"""")
    assertEquals(corrected(plain), Right(Bundle.Corrected(plain, Vector.empty)))

  test("a start at 0 is 1, an end at 0 is -1, a start before -10000000 is it; each change is listed"):
    val payload = envelope(
      ""","period":{"start":0,"end":50},"names":[{"name":"a","period":{"start":-30,"end":0}},{"name":"b"}],""" +
        """"relations":[{"parentId":"p","period":{"start":-14000001}}],"types":[{"typeLabel":"t","period":{"end":0}}]"""
    )
    val result = corrected(payload).fold(problems => fail(problems.toString), identity)
    assertEquals(
      result.changes.map(change => (change.field, change.before, change.after)),
      Vector(
        (Bundle.Corrected.Field("period"), span("0..50"), span("1..50")),
        (Bundle.Corrected.Field("names[0].period"), span("-30..0"), span("-30..-1")),
        (Bundle.Corrected.Field("relations[0].period"), span("-14000001.."), span("-10000000..")),
        (Bundle.Corrected.Field("types[0].period"), span("..0"), span("..-1"))
      )
    )
    assert(result.changes.forall(change => change.entry == entry.name && change.line == line))
    assertEquals(BundleEncoding.checked(entry, result.payload, line), Right(()))
    val text = Bundle.Payload.text(result.payload)
    assert(text.contains(""""period":{"end":50,"start":1}"""), text)
    assert(text.contains(""""period":{"end":-1,"start":-30}"""), text)
    assert(text.contains(""""period":{"start":-10000000}"""), text)
    assert(text.contains(""""period":{"end":-1}"""), text)
    assert(text.contains(""""name":"b""""), text)
    assertEquals(corrected(result.payload), Right(Bundle.Corrected(result.payload, Vector.empty)))
    assert(
      result.changes.head.note.toString.contains("entities/places.ndjson line 7: period 0..50 read as 1..50"),
      result.changes.head.note.toString
    )

  test("a span no correction makes historical refuses the record, naming the line and the field"):
    val onlyZero = envelope(""","period":{"start":0,"end":0}""")
    assertEquals(
      corrected(onlyZero),
      Left(
        NonEmptyVector.one(
          Bundle.Refused.UncorrectableSpan(entry.name, line, Bundle.Corrected.Field("period"), span("0..0"))
        )
      )
    )
    val tooLate = envelope(""","names":[{"name":"a","period":{"start":5,"end":2000000}}]""")
    assertEquals(
      corrected(tooLate),
      Left(
        NonEmptyVector.one(
          Bundle.Refused
            .UncorrectableSpan(entry.name, line, Bundle.Corrected.Field("names[0].period"), span("5..2000000"))
        )
      )
    )
    val inverted = envelope(""","period":{"start":10,"end":5}""")
    assert(corrected(inverted).isLeft)

  test("the bounds' verdict: kept when historical, fixed by the rule, unfixable otherwise"):
    assertEquals(span("-1..1").verdict, Bundle.Corrected.Bounds.Verdict.Kept)
    assertEquals(span("..").verdict, Bundle.Corrected.Bounds.Verdict.Kept)
    assertEquals(span("0..").verdict, Bundle.Corrected.Bounds.Verdict.Fixed(span("1..")))
    assertEquals(span("-20000000..-20000000").verdict, Bundle.Corrected.Bounds.Verdict.Unfixable)
    assertEquals(span("0..0").verdict, Bundle.Corrected.Bounds.Verdict.Unfixable)

  test("what a record says that its typed line does not write back is listed by path; nulls and empties are not"):
    val read = Bundle.Payload.read(
      """{"uid":"u","plan":{"steps":[{"tool":"a","extra":1},{"tool":"b"}],"budget":null,"hint":"h"},""" +
        """"creator":{"kind":"agent","run":"r1"},"tags":[],"meta":{},"rev":"x"}"""
    )
    val written = Bundle.Payload.read(
      """{"uid":"u","plan":{"steps":[{"tool":"a"},{"tool":"b"}]},"creator":{"kind":"agent"},"tags":[]}"""
    )
    assertEquals(
      BundleEncoding.unkept(entry, read = read, written = written, line),
      Some(
        Bundle.Corrected.Unkept(
          entry.name,
          line,
          NonEmptyVector.of(
            Bundle.Corrected.Field("plan.steps[0].extra"),
            Bundle.Corrected.Field("plan.hint"),
            Bundle.Corrected.Field("creator.run")
          )
        )
      )
    )
    assertEquals(BundleEncoding.unkept(entry, read = written, written = written, line), None)
    assert(
      BundleEncoding
        .unkept(entry, read = read, written = written, line)
        .exists(_.note.toString.contains("entities/places.ndjson line 7: plan.steps[0].extra, plan.hint, creator.run"))
    )

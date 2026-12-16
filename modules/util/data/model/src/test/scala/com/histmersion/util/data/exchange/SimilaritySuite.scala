package com.histmersion
package util.data.exchange

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class SimilaritySuite extends FunSuite:
  private def check(law: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), law)
    assert(result.passed, result.toString)

  test("title keys use the main title and its first three significant words"):
    assertEquals(Fingerprint.Text.mainTitle(Fingerprint.Text("The Book: A subtitle")), Fingerprint.Text("The Book"))
    assertEquals(
      Fingerprint.Text.titleKey(Fingerprint.Text("The History of Near Eastern Cultures: New Notes")),
      Fingerprint.Text("eastern history near")
    )
    assertEquals(
      Fingerprint.Text.words(Fingerprint.Text("Güterbock — Selected Writings")),
      Fingerprint.Text("guterbock selected writings")
    )

  test("personal names match initials, surname particles, double surnames, life dates and changed ordering"):
    import Fingerprint.AuthorAgreement
    val left = Vector(Fingerprint.Text("Lopez-Ruiz, C."), Fingerprint.Text("H. G. Güterbock"))
    val right = Vector(Fingerprint.Text("Güterbock, Hans G."), Fingerprint.Text("Carolina Lopez Ruiz"))
    assertEquals(Fingerprint.Text.authorsAgreement(left = left, right = right), AuthorAgreement.Same)
    assertEquals(
      Fingerprint.Text.authorsAgreement(
        left = Vector(Fingerprint.Text("Harrison, Jane Ellen, 1850-1928")),
        right = Vector(Fingerprint.Text("Jane Harrison"))
      ),
      AuthorAgreement.Same
    )
    assertEquals(
      Fingerprint.Text.surnameKeys(Fingerprint.Text("van der Meer, Jan")),
      Set(Fingerprint.Text("vandermeer"), Fingerprint.Text("meer"))
    )
    assertEquals(Fingerprint.Text.authorsAgreement(left = left, right = Vector.empty), AuthorAgreement.Unknown)
    assertEquals(
      Fingerprint.Text.authorsAgreement(left = left, right = Vector(Fingerprint.Text("Someone Else"))),
      AuthorAgreement.Disjoint
    )
    assertEquals(
      Fingerprint.Text.authorsAgreement(left = left, right = Vector(Fingerprint.Text("Lopez Ruiz, Carolina"))),
      AuthorAgreement.FirstAuthor
    )

  test("Jaro-Winkler retains the prefix bonus and token Jaccard retains empty-set identity"):
    val score = Fingerprint.Text.jaroWinkler(left = Fingerprint.Text("martha"), right = Fingerprint.Text("marhta"))
    val order = summon[Ordering[Fingerprint.Similarity]]
    assert(order.gt(score, Fingerprint.Similarity(0.961d)))
    assert(order.lt(score, Fingerprint.Similarity(0.962d)))
    assertEquals(Fingerprint.Text.jaccard(left = Set.empty, right = Set.empty), Fingerprint.Similarity(1d))
    assertEquals(
      Fingerprint.Text.jaccard(left = Set(Fingerprint.Text("one")), right = Set(Fingerprint.Text("other"))),
      Fingerprint.Similarity(0d)
    )

  test("generated similarities stay bounded and signatures are deterministic"):
    val samples: Vector[Fingerprint.Text] = Vector(
      Fingerprint.Text(""),
      Fingerprint.Text("one two three four five"),
      Fingerprint.Text("a b c d e f g h"),
      Fingerprint.Text("a b c d e f g h i"),
      Fingerprint.Text("é 𐎀 é"),
      Fingerprint.Text("repeat repeat repeat")
    )
    check(Prop.forAll(Gen.oneOf(samples), Gen.oneOf(samples)) { (left, right) =>
      val one = MinHash.Text
        .sketch(MinHash.Text.lift.carried(left), MinHash.Size(32), MinHash.Shingle(5), MinHash.Seed(0x9e3779b9))
      val other = MinHash.Text
        .sketch(MinHash.Text.lift.carried(right), MinHash.Size(32), MinHash.Shingle(5), MinHash.Seed(0x9e3779b9))
      val order = summon[Ordering[Fingerprint.Similarity]]
      one.minima.size == 32 && one.similarity(one) == Fingerprint.Similarity(1d) &&
      one.similarity(other) == other.similarity(one) &&
      order.gteq(one.similarity(other), Fingerprint.Similarity(0d)) &&
      order.lteq(one.similarity(other), Fingerprint.Similarity(1d)) &&
      one == MinHash.Text
        .sketch(MinHash.Text.lift.carried(left), MinHash.Size(32), MinHash.Shingle(5), MinHash.Seed(0x9e3779b9))
    })

  test("sketches of different sizes or missing signatures have no measured overlap"):
    val text = MinHash.Text("one two three four five six")
    val one = MinHash.Text.sketch(text, MinHash.Size(32), MinHash.Shingle(5), MinHash.Seed(0x9e3779b9))
    val other = MinHash.Text.sketch(text, MinHash.Size(64), MinHash.Shingle(5), MinHash.Seed(0x9e3779b9))
    assertEquals(one.similarity(other), Fingerprint.Similarity(0d))
    assertEquals(one.similarity(MinHash(Vector.empty)), Fingerprint.Similarity(0d))
    val empty = MinHash.Text.sketch(text, MinHash.Size(0), MinHash.Shingle(5), MinHash.Seed(0x9e3779b9))
    assertEquals(empty.minima, Vector.empty)
    assertEquals(empty.similarity(empty), Fingerprint.Similarity(0d))

  test("the injected seed selects deterministic sketch permutations"):
    val text = MinHash.Text("one two three four five six")
    val seeded = MinHash.Text.sketch(text, MinHash.Size(32), MinHash.Shingle(5), MinHash.Seed(17))
    val repeated = MinHash.Text.sketch(text, MinHash.Size(32), MinHash.Shingle(5), MinHash.Seed(17))
    val different = MinHash.Text.sketch(text, MinHash.Size(32), MinHash.Shingle(5), MinHash.Seed(19))
    assertEquals(seeded, repeated)
    assertNotEquals(seeded.minima, different.minima)

  test("match weights sum in the declared evidence order"):
    assertEquals(
      MatchWeights.Weight.total(Vector(MatchWeights.Weight(3d), MatchWeights.Weight(-2d), MatchWeights.Weight(0.5d))),
      MatchWeights.Weight(1.5d)
    )

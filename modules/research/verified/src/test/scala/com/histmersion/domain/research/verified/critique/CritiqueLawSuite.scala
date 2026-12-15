package com.histmersion
package domain.research.verified.critique

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}
import stainless.collection.{Cons, List as Proved, Nil}

final class CritiqueLawSuite extends FunSuite:
  private def proved[A](items: Vector[A]): Proved[A] =
    items.foldRight[Proved[A]](Nil[A]())((item, rest) => Cons(item, rest))

  private def ids: Gen[BigInt] = Gen.choose(0, 5).map(BigInt(_))
  private def works: Gen[Work] = ids.map(Work(_))
  private def kinds: Gen[Kind] =
    Gen.oneOf(Kind.Challenges, Kind.Refutes, Kind.Updates, Kind.SupersededBy, Kind.Unrelated)
  private def links: Gen[Vector[Link]] =
    Gen
      .listOfN(8, Gen.zip(works, works, kinds))
      .map(_.toVector.map((src, dst, kind) => Link(src = src, dst = dst, kind)))
  private def unit: Gen[Vector[Work]] = Gen.listOfN(3, works).map(_.toVector)
  private def units: Gen[Vector[Vector[Work]]] = Gen.listOfN(3, unit).map(_.toVector)
  private def pairs: Gen[Vector[Pair]] =
    Gen.listOfN(2, Gen.zip(works, works)).map(_.toVector.map((src, dst) => Pair(src = src, dst = dst)))

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  private def disagreeing(kind: Kind): Boolean = kind match
    case Kind.Challenges | Kind.Refutes | Kind.Updates | Kind.SupersededBy => true
    case Kind.Unrelated                                                    => false

  private def checks(checklist: Checklist): Vector[Check] =
    Vector
      .range(0, Checklist.count(checklist).toInt)
      .map(index =>
        Checklist.at(
          checklist,
          BigInt(index),
          Check(
            src = Work(-1),
            dst = Work(-1),
            challenges = false,
            refutes = false,
            updates = false,
            superseded = false,
            state = State.Open
          )
        )
      )

  test("the checklist lists every eligible directed disagreement once, in order, with its kinds and its state"):
    holds(Prop.forAll(units, links, pairs) { (cited, all, reasons) =>
      val citing = cited.flatten.map(_.id).toSet
      val eligible = all.filter(link =>
        disagreeing(link.kind) && link.src.id != link.dst.id && (citing(link.src.id) || citing(link.dst.id))
      )
      val expected = eligible.map(link => (link.src.id, link.dst.id)).distinct.sorted
      val listed = checks(Checklist.of(proved(cited.map(proved)), proved(all), proved(reasons)))
      val sameKinds = listed.forall { check =>
        val kindsHere = eligible.filter(link => link.src.id == check.src.id && link.dst.id == check.dst.id).map(_.kind)
        def has(kind: Kind): Boolean = kindsHere.exists(found => Kind.same(kind = found, other = kind))
        check.challenges == has(Kind.Challenges) && check.refutes == has(Kind.Refutes) &&
        check.updates == has(Kind.Updates) && check.superseded == has(Kind.SupersededBy)
      }
      val sameStates = listed.forall { check =>
        val (src, dst) = (check.src.id, check.dst.id)
        val addressed = cited.exists(unit => unit.exists(_.id == src) && unit.exists(_.id == dst))
        val reasoned = reasons.exists(pair =>
          (pair.src.id == src && pair.dst.id == dst) || (pair.src.id == dst && pair.dst.id == src)
        )
        State.same(
          state = check.state,
          other = if addressed then State.Addressed else if reasoned then State.Reasoned else State.Open
        )
      }
      listed.map(check => (check.src.id, check.dst.id)) == expected && sameKinds && sameStates
    })

  private def evidence: Gen[Vector[Evidence]] =
    Gen
      .listOfN(
        4,
        Gen.zip(works, Gen.choose(0, 2).map(id => Name(BigInt(id))), Gen.oneOf(Strength.Strong, Strength.Weak))
      )
      .map(_.toVector.map((partner, name, strength) => Evidence(partner, name, strength)))

  test("the repairs name each eligible partner once, its lowest critic, its evidence and master's mechanical rule"):
    holds(Prop.forAll(unit, unit, Gen.listOfN(2, Gen.choose(0, 2)), links, evidence) {
      (cited, anywhere, citedNames, all, found) =>
        val here = cited.map(_.id).toSet
        val names = citedNames.toVector.map(id => Name(BigInt(id)))
        def first(partner: BigInt): Option[Evidence] = found.find(_.partner.id == partner)
        def critics(partner: BigInt): Vector[BigInt] =
          all
            .filter(link => disagreeing(link.kind) && link.src.id != link.dst.id)
            .flatMap(link =>
              if link.dst.id == partner && here(link.src.id) then Vector(link.src.id)
              else if link.src.id == partner && here(link.dst.id) then Vector(link.dst.id)
              else Vector.empty
            )
        val partners = all
          .flatMap(link => Vector(link.src.id, link.dst.id))
          .distinct
          .filter(partner => !here(partner) && critics(partner).nonEmpty && first(partner).nonEmpty)
          .sorted
        val decided =
          Repairs.of(unit = proved(cited), anywhere = proved(anywhere), proved(names), proved(all), proved(found))
        val listed = Vector
          .range(0, Repairs.count(decided).toInt)
          .map(index =>
            Repairs.at(decided, BigInt(index), Hit(partner = Work(-1), critic = Work(-1), Name(-1), mechanical = false))
          )
        listed.map(_.partner.id) == partners && listed.forall { hit =>
          val partner = hit.partner.id
          val evidenced = first(partner).get
          val shared = names.exists(_.id == evidenced.name.id) ||
            partners.exists(other => other != partner && first(other).exists(_.name.id == evidenced.name.id))
          hit.critic.id == critics(partner).min && hit.name.id == evidenced.name.id &&
          hit.mechanical == (anywhere.exists(_.id == partner) && (Strength.strong(evidenced.strength) || !shared))
        }
    })

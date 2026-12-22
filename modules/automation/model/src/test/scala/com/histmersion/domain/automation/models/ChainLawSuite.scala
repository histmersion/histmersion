package com.histmersion
package domain.automation.models

import util.nonempty.NonEmptyVector

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.Instant

final class ChainLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  private def ref(wire: String): ModelRef =
    ModelRef.Wire.parsed(ModelRef.Wire.lift.carried(Misread.Text.of(wire))).toOption.get

  private val why = NonEmptyVector.one(Misread.Repeated(Misread.What.Model, Misread.Text.of("x")))
  private def at(seconds: Long): Spend.At = Spend.At.of(Instant.parse("2026-12-19T10:00:00Z").plusSeconds(seconds))

  private val standings: Gen[Chain.Standing] = Gen.oneOf(
    Gen.const(Chain.Standing.Usable),
    Gen.const(Chain.Standing.Unready(why)),
    Gen.const(Chain.Standing.Unavailable(why)),
    for
      frees <- Gen.option(Gen.choose(0L, 100_000L).map(at))
      held <- Gen.option(Gen.oneOf(Billing.Pool("claude-plan"), Billing.Pool("chatgpt-plan")))
      plan <- Gen.oneOf(Chain.PlanBlocked.values.toSeq)
    yield Chain.Standing.Exhausted(why, frees, held, plan)
  )

  private val links: Gen[Vector[(ModelRef, Chain.Standing, Chain.Paid)]] =
    for
      size <- Gen.choose(0, 7)
      states <- Gen.listOfN(size, Gen.zip(standings, Gen.oneOf(Chain.Paid.values.toSeq)))
    yield states.toVector.zipWithIndex.map { case ((standing, paid), index) =>
      (ref(s"provider$index:model$index"), standing, paid)
    }

  private def choice(links: Vector[(ModelRef, Chain.Standing, Chain.Paid)], fallthrough: Chain.Fallthrough) =
    val chain = Chain.of(links.map(_._1)).toOption.get
    val standing = links.map((model, state, _) => model -> state).toMap
    val paid = links.map((model, _, cost) => model -> cost).toMap
    chain.choose(model => standing(model), model => paid(model), fallthrough)

  @scala.annotation.tailrec
  private def eligible(
      links: List[(ModelRef, Chain.Standing, Chain.Paid)],
      fallthrough: Chain.Fallthrough,
      planHit: Boolean
  ): Option[ModelRef] =
    links match
      case Nil                             => None
      case (model, standing, paid) :: rest =>
        if planHit && fallthrough == Chain.Fallthrough.Refused && paid == Chain.Paid.Paid then
          eligible(rest, fallthrough, planHit)
        else
          standing match
            case Chain.Standing.Usable                   => Some(model)
            case Chain.Standing.Exhausted(_, _, _, plan) =>
              eligible(rest, fallthrough, planHit || plan == Chain.PlanBlocked.Blocked)
            case Chain.Standing.Unready(_) | Chain.Standing.Unavailable(_) => eligible(rest, fallthrough, planHit)

  test("the first usable model in chain order is picked, and a paid one after a spent plan only with fallthrough"):
    holds(Prop.forAll(links, Gen.oneOf(Chain.Fallthrough.values.toSeq)) { (links, fallthrough) =>
      val picked = choice(links, fallthrough) match
        case Chain.Choice.Picked(model, _)                                 => Some(model)
        case Chain.Choice.Unusable(_) | Chain.Choice.Exhausted(_, _, _, _) => None
      picked == eligible(links.toList, fallthrough, planHit = false)
    })

  test("incremental fact requests reach the same choice without asking beyond the pick"):
    holds(Prop.forAll(links, Gen.oneOf(Chain.Fallthrough.values.toSeq)) { (links, fallthrough) =>
      val chain = Chain.of(links.map(_._1)).toOption.get
      val states = links.map((model, standing, _) => model -> standing).toMap
      val prices = links.map((model, _, paid) => model -> paid).toMap
      @scala.annotation.tailrec
      def visit(known: Map[ModelRef, Chain.Standing], asked: Vector[ModelRef]): (Chain.Choice, Vector[ModelRef]) =
        chain.inspect(known, prices(_), fallthrough) match
          case Chain.Inspection.Need(model)   => visit(known.updated(model, states(model)), asked :+ model)
          case Chain.Inspection.Chosen(found) => found -> asked
      val (found, asked) = visit(Map.empty, Vector.empty)
      val bounded = found match
        case Chain.Choice.Picked(model, _) =>
          val later = links.map(_._1).dropWhile(_ != model).drop(1).toSet
          asked.forall(ref => !later.contains(ref))
        case Chain.Choice.Unusable(_) | Chain.Choice.Exhausted(_, _, _, _) => true
      found == choice(links, fallthrough) && asked.distinct == asked && bounded
    })

  test("a paid model blocked by consent is never requested as an unknown fact"):
    val first = ref("claude-code:sonnet")
    val second = ref("anthropic:sonnet")
    val third = ref("local:qwen")
    val chain = Chain.of(Vector(first, second, third)).toOption.get
    val known = Map(
      first -> Chain.Standing.Exhausted(
        why,
        Some(at(500)),
        Some(Billing.Pool("claude-plan")),
        Chain.PlanBlocked.Blocked
      )
    )
    assertEquals(
      chain.inspect(
        known,
        model => if model == second then Chain.Paid.Paid else Chain.Paid.Free,
        Chain.Fallthrough.Refused
      ),
      Chain.Inspection.Need(third)
    )

  test("with fallthrough allowed, the pick is exactly the first usable model"):
    holds(Prop.forAll(links) { links =>
      val first = links.collectFirst { case (model, Chain.Standing.Usable, _) => model }
      choice(links, Chain.Fallthrough.Allowed) match
        case Chain.Choice.Picked(model, _)                                 => first.contains(model)
        case Chain.Choice.Unusable(_) | Chain.Choice.Exhausted(_, _, _, _) => first.isEmpty
    })

  test("every model before the pick is passed over once: the unready first, then the spent, each in chain order"):
    holds(Prop.forAll(links, Gen.oneOf(Chain.Fallthrough.values.toSeq)) { (links, fallthrough) =>
      val order = links.map(_._1).zipWithIndex.toMap
      def ascending(models: Vector[ModelRef]): Boolean =
        models.map(order).zip(models.map(order).drop(1)).forall((one, other) => one < other)
      choice(links, fallthrough) match
        case Chain.Choice.Picked(model, passed) =>
          val spent = passed.collect { case exhausted @ Chain.Passed(_, Chain.Why.Exhausted(_)) => exhausted }
          val rest = passed.filterNot(spent.contains)
          passed.map(_.model).toSet == links.map(_._1).takeWhile(_ != model).toSet &&
          passed.length == order(model) && ascending(rest.map(_.model)) && ascending(spent.map(_.model))
        case Chain.Choice.Unusable(passed) =>
          passed.map(_.model) == links.map(_._1)
        case Chain.Choice.Exhausted(passed, _, _, _) =>
          passed.map(_.model).toSet == links.map(_._1).toSet && passed.length == links.length
    })

  test("the choice is the same every time it is asked, and models after the pick do not change it"):
    holds(Prop.forAll(links, Gen.oneOf(Chain.Fallthrough.values.toSeq), standings) { (links, fallthrough, other) =>
      val first = choice(links, fallthrough)
      val changedAfter = first match
        case Chain.Choice.Picked(model, _) =>
          val index = links.indexWhere(_._1 == model)
          links.zipWithIndex.map { case ((ref, standing, paid), at) =>
            (ref, if at > index then other else standing, paid)
          }
        case Chain.Choice.Unusable(_) | Chain.Choice.Exhausted(_, _, _, _) => links
      first == choice(links, fallthrough) && first == choice(changedAfter, fallthrough)
    })

  test("an exhausted chain frees at its earliest model's reset and names the pools held"):
    val (one, two, three) = (ref("claude-code:sonnet"), ref("codex:gpt-5"), ref("anthropic:haiku"))
    val chain = Chain.of(Vector(one, two, three)).toOption.get
    val standing = Map(
      one -> Chain.Standing.Exhausted(why, Some(at(500)), Some(Billing.Pool("claude-plan")), Chain.PlanBlocked.Blocked),
      two -> Chain.Standing.Exhausted(why, Some(at(100)), None, Chain.PlanBlocked.Clear),
      three -> Chain.Standing.Usable
    )
    val paid = Map(one -> Chain.Paid.Free, two -> Chain.Paid.Free, three -> Chain.Paid.Paid)
    assertEquals(
      chain.choose(model => standing(model), model => paid(model), Chain.Fallthrough.Refused),
      Chain.Choice.Exhausted(
        Vector(
          Chain.Passed(one, Chain.Why.Exhausted(why)),
          Chain.Passed(two, Chain.Why.Exhausted(why)),
          Chain.Passed(three, Chain.Why.PlanOnly)
        ),
        Some(Chain.Frees(two, at(100))),
        Vector(Billing.Pool("claude-plan")),
        Chain.PlanBlocked.Blocked
      )
    )
    assertEquals(
      chain.choose(model => standing(model), model => paid(model), Chain.Fallthrough.Allowed),
      Chain.Choice.Picked(
        three,
        Vector(Chain.Passed(one, Chain.Why.Exhausted(why)), Chain.Passed(two, Chain.Why.Exhausted(why)))
      )
    )

  test("a chain is models separated by >, tried in order; blank is none; a model named twice is refused"):
    val sonnet = ref("claude-code:sonnet")
    val qwen = ref("local:qwen2.5-coder:32b")
    assertEquals(
      Chain.Spec.chain(Chain.Spec("claude-code:sonnet > local:qwen2.5-coder:32b")).map(_.models),
      Right(Vector(sonnet, qwen))
    )
    assertEquals(Chain.Spec.chain(Chain.Spec("  ")).map(_.models), Right(Vector.empty))
    assertEquals(
      Chain.Spec.chain(Chain.Spec("claude-code:sonnet > claude-code:sonnet")),
      Left(NonEmptyVector.one(Misread.Repeated(Misread.What.Model, Misread.Text.of("claude-code:sonnet"))))
    )
    assert(Chain.Spec.chain(Chain.Spec("local: > nothing")).left.exists(_.length == 2))

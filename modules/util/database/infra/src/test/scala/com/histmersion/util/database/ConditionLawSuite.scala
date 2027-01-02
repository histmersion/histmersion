package com.histmersion
package util.database

import com.augustnagro.magnum.{sql, Frag}
import munit.FunSuite

final class ConditionLawSuite extends FunSuite:
  private val atoms: Vector[Frag] = Vector(
    sql"TRUE",
    sql"FALSE",
    sql"TRUE OR FALSE",
    sql"FALSE OR FALSE",
    sql"FALSE AND TRUE",
    sql"NOT FALSE",
    sql"NOT TRUE OR FALSE"
  )

  private val lists: Vector[Vector[Frag]] =
    (0 to 3).toVector.flatMap(size => Vector.fill(size)(atoms).foldLeft(Vector(Vector.empty[Frag]))(extended))

  private def extended(prefixes: Vector[Vector[Frag]], choices: Vector[Frag]): Vector[Vector[Frag]] =
    prefixes.flatMap(prefix => choices.map(prefix :+ _))

  private def truth(condition: Frag): Boolean = evaluated(condition.sqlString)

  private def evaluated(text: String): Boolean = BooleanSql.evaluated(text).getOrElse(fail(s"not a condition: $text"))

  extension (condition: Frag)
    private def agrees(other: Frag): Unit =
      assertEquals(truth(condition), truth(other), s"${condition.sqlString} against ${other.sqlString}")

  test("the evaluator reads SQL's precedence: NOT before AND before OR"):
    assertEquals(BooleanSql.evaluated("TRUE OR TRUE AND FALSE"), Some(true))
    assertEquals(BooleanSql.evaluated("NOT TRUE OR TRUE"), Some(true))
    assertEquals(BooleanSql.evaluated("NOT (TRUE OR TRUE)"), Some(false))
    assertEquals(BooleanSql.evaluated("(TRUE"), None)

  test("allOf holds exactly when every part holds, anyOf when some part holds"):
    lists.foreach { parts =>
      assertEquals(truth(Condition.allOf(parts)), parts.forall(truth), parts.map(_.sqlString))
      assertEquals(truth(Condition.anyOf(parts)), parts.exists(truth), parts.map(_.sqlString))
    }

  test("the empty conjunction is TRUE, the empty disjunction FALSE"):
    assertEquals(Condition.allOf(Vector.empty).sqlString, "TRUE")
    assertEquals(Condition.anyOf(Vector.empty).sqlString, "FALSE")

  test("TRUE is allOf's identity and FALSE anyOf's, and one part stands for itself"):
    lists.foreach { parts =>
      Condition.allOf(sql"TRUE" +: parts).agrees(Condition.allOf(parts))
      Condition.allOf(parts :+ sql"TRUE").agrees(Condition.allOf(parts))
      Condition.anyOf(sql"FALSE" +: parts).agrees(Condition.anyOf(parts))
      Condition.anyOf(parts :+ sql"FALSE").agrees(Condition.anyOf(parts))
    }
    atoms.foreach { atom =>
      Condition.allOf(Vector(atom)).agrees(atom)
      Condition.anyOf(Vector(atom)).agrees(atom)
    }

  test("nesting is associative: grouping the parts never changes the answer"):
    for
      left <- lists
      right <- lists.take(60)
    do
      Condition.allOf(Vector(Condition.allOf(left), Condition.allOf(right))).agrees(Condition.allOf(left ++ right))
      Condition.anyOf(Vector(Condition.anyOf(left), Condition.anyOf(right))).agrees(Condition.anyOf(left ++ right))

  test("a combined condition binds as one operand wherever it is embedded"):
    lists.foreach { parts =>
      val all = Condition.allOf(parts)
      val any = Condition.anyOf(parts)
      assertEquals(evaluated(s"NOT ${all.sqlString}"), !parts.forall(truth), all.sqlString)
      assertEquals(evaluated(s"NOT ${any.sqlString}"), !parts.exists(truth), any.sqlString)
      assertEquals(evaluated(s"FALSE AND ${any.sqlString}"), false, any.sqlString)
      assertEquals(evaluated(s"${all.sqlString} OR TRUE"), true, all.sqlString)
    }

  test("it agrees with the reducers it replaced wherever their parts came parenthesised"):
    lists.filter(_.nonEmpty).foreach { parts =>
      val wrapped = parts.map(part => sql"($part)")
      Condition.allOf(wrapped).agrees(wrapped.reduceLeft((one, other) => sql"$one AND $other"))
      Condition.allOf(wrapped).agrees(wrapped.reduceLeft((one, other) => sql"($one AND $other)"))
      Condition.anyOf(wrapped).agrees(sql"(${wrapped.reduceLeft((one, other) => sql"$one OR $other")})")
    }

  test("an unparenthesised OR part no longer captures the next part"):
    val parts = Vector(sql"TRUE OR FALSE", sql"FALSE")
    assert(truth(parts.reduceLeft((one, other) => sql"$one AND $other")))
    assert(!truth(Condition.allOf(parts)))
    assertEquals(Condition.allOf(parts).sqlString, "((TRUE OR FALSE) AND (FALSE))")

  test("parameters keep the parts' textual order"):
    val first = 1
    val second = 2
    val third = 3
    val combined =
      Condition.anyOf(Vector(Condition.allOf(Vector(sql"a = $first", sql"b = $second")), sql"c = $third"))
    assertEquals(combined.params.toVector.map(_.toString), Vector("1", "2", "3"))
    assertEquals(combined.sqlString, "((((a = ?) AND (b = ?))) OR (c = ?))")

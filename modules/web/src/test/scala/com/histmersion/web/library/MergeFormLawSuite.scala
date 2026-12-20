package com.histmersion
package web.library

import api.data.exchange.Merge

import munit.FunSuite

final class MergeFormLawSuite extends FunSuite:
  private val first = Merge.Issue.Id("first")
  private val second = Merge.Issue.Id("second")

  test("a decision replaces only its issue and is idempotent"):
    val initial = MergeForm.deciding(MergeForm.empty, second, Some(Merge.Text("both")))
    val once = MergeForm.deciding(initial, first, Some(Merge.Text("keep-left")))
    val twice = MergeForm.deciding(once, first, Some(Merge.Text("keep-left")))
    assertEquals(twice.resolve, once.resolve)
    assertEquals(twice.resolve.map(_.issue), Vector(second, first))
    assertEquals(twice.policy, initial.policy)

  test("clearing a decision restores the default without affecting other issues"):
    val initial = MergeForm.deciding(MergeForm.empty, second, Some(Merge.Text("both")))
    val decided = MergeForm.deciding(initial, first, Some(Merge.Text("keep-right")))
    assertEquals(MergeForm.deciding(decided, first, None).resolve, initial.resolve)

  test("every offered decision has a distinct wire word"):
    val words = Merge.Issue.Alternative.values.toVector.map(MergeForm.word)
    assertEquals(words.distinct.size, words.size)
    assertEquals(MergeForm.word(Merge.Issue.Alternative.KeepLeft), Merge.Text("keep-left"))

  test("every apply state has a distinct readable label"):
    val labels = Merge.Apply.State.values.toVector.map(MergeForm.stateWord)
    assertEquals(labels.distinct.size, labels.size)
    assertEquals(MergeForm.stateWord(Merge.Apply.State.Interrupted), "Interrupted")

package com.histmersion
package util.runtime

trait Live[A]:
  def current: A
  def retained(using pinned: Hot.Pinned): A =
    val _ = pinned
    current

object Live:
  def fixed[A](value: A): Live[A] = new Live[A]:
    def current: A = value

  def of[A](graph: Graph[?, ?], hot: Hot[A]): Live[A] = new Live[A]:
    def current: A = graph.pinned(hot.value)
    override def retained(using Hot.Pinned): A = hot.value

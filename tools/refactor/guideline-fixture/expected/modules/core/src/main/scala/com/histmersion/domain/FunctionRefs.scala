package com.histmersion
package domain

object FunctionRefs:
  export Status.Wire as Key
  def applied(raws: List[String]): List[Citekey] = raws.map(Citekey.apply)
  def assumed(raws: List[String]): List[Slug] = raws.map(Slug.assume)
  def aliased(raws: List[String]): List[Key] = raws.map(Key.apply)
  def lambda(raws: List[String]): List[Citekey] = raws.map(Citekey(_))
  def direct(raw: String): Citekey = Citekey.apply(raw)
  def fixed: Citekey = Citekey.apply("fixed")

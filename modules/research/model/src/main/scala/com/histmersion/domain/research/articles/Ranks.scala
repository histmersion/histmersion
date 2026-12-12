package com.histmersion
package domain.research.articles

import domain.library.Citekey
import domain.research.verified.critique.{Name as ProvedName, Work}

final class Ranks private (citekeys: Vector[Citekey], names: Vector[Pairing.Name]):
  private val works: Map[Citekey, Work] =
    citekeys.zipWithIndex.map((citekey, rank) => citekey -> Work(BigInt(rank))).toMap
  private val proved: Map[Pairing.Name, ProvedName] =
    names.zipWithIndex.map((name, rank) => name -> ProvedName(BigInt(rank))).toMap

  def work(citekey: Citekey): Work = works(citekey)

  def citekey(work: Work): Citekey = citekeys(work.id.toInt)

  def name(name: Pairing.Name): ProvedName = proved(name)

  def named(name: ProvedName): Pairing.Name = names(name.id.toInt)

object Ranks:
  def of(citekeys: Vector[Citekey], names: Vector[Pairing.Name]): Ranks =
    Ranks(citekeys = citekeys.distinct.sorted, names = names.distinct)

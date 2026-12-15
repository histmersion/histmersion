package com.histmersion
package util.data.verified.exchange

final case class Mapping(from: Mapping.Key, to: Mapping.Key)

object Mapping:
  final case class Key private[data] (private[data] val rank: BigInt)

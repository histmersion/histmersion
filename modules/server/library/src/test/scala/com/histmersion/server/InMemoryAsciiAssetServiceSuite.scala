package com.histmersion
package server

import kernel.Like

final class InMemoryAsciiAssetServiceSuite extends InMemoryAssetServiceSuite:
  override protected def folding: Like.Folding = Like.Folding.Ascii

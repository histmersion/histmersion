package com.histmersion.api.kernel.operation

import com.histmersion.api.kernel.Markdown

trait Rendered[Op[_, _]]:
  def markdown[I, O](declared: Op[I, O], asked: I, answer: O): Markdown

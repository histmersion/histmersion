package com.histmersion.web.canary

import com.raquo.laminar.defs.styles.StyleProps

final class Hidden(props: StyleProps):
  def shown: Int = props.display

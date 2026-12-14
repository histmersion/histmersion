object Example:
  val empty = Projection()
  val named = Projection(argument = Some(name))
  val existing = Projection(confirmation = Some(prompt))
  val unrelated = Other()

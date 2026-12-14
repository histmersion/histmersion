object Example:
  val empty = Projection(confirmation = None)
  val named = Projection(argument = Some(name), confirmation = None)
  val existing = Projection(confirmation = Some(prompt))
  val unrelated = Other()

---
name: transactions
description: Use when writing a Histmersion repository method or opening a database transaction.
---

# Transactions (G13, G14, G76–G78)

- **Services own transactions,** through `util.database.Transactor`:
  - `read` for one connection;
  - `transact` for a write transaction, which an exception rolls back.
- **A repository method takes the connection it runs in.** It never opens one, and it is private to its feature.
- **Callers hold a `Transactor`,** never a `DataSource`. Only `util.database` mints transactions.
- **A write needs a write transaction, by type.** No nested or escaping transactions.
- **No I/O while a transaction is open,** and no transaction used from a fork.
- **Every write takes the maintenance permit.** No discarded outcome of a write.

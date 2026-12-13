import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { DatabaseSync, type SQLInputValue } from "node:sqlite";
import { fileURLToPath } from "node:url";

const MIGRATION_PATH = resolve(
  dirname(fileURLToPath(import.meta.url)),
  "../../migrations/0001_groups.sql",
);
const SCHEMA_SQL = readFileSync(MIGRATION_PATH, "utf8");

export interface TestBuddyDb extends D1Database {
  failWrites: boolean;
  queryCount: number;
  resetCounts(): void;
  sqlite: DatabaseSync;
}

function normalizeParam(value: unknown): SQLInputValue {
  if (value === undefined || value === null) {
    return null;
  }
  if (typeof value === "boolean") {
    return value ? 1 : 0;
  }
  if (
    typeof value === "string" ||
    typeof value === "number" ||
    typeof value === "bigint" ||
    value instanceof Uint8Array
  ) {
    return value;
  }
  return String(value);
}

/**
 * Real in-memory SQLite adapter matching Cloudflare D1's `prepare/bind/first/all/run/batch` API
 * and loading `migrations/0001_groups.sql` directly so tests exercise actual constraints & JOINs.
 */
export function createTestBuddyDb(): TestBuddyDb {
  const sqlite = new DatabaseSync(":memory:");
  sqlite.exec(SCHEMA_SQL);

  const wrapper: TestBuddyDb = {
    failWrites: false,
    queryCount: 0,
    resetCounts() {
      wrapper.queryCount = 0;
    },
    sqlite,

    prepare(query: string): D1PreparedStatement {
      let bound: SQLInputValue[] = [];
      const stmt = sqlite.prepare(query);

      const isWriteQuery = /^\s*(INSERT|UPDATE|DELETE|CREATE|DROP|ALTER)/i.test(query);

      const buildResult = <T>(results: T[], changes: number): D1Result<T> => ({
        results,
        success: true,
        meta: {
          duration: 0,
          size_after: 0,
          rows_read: results.length,
          rows_written: changes,
          last_row_id: 0,
          changed_db: changes > 0,
          changes,
        },
      });

      const prepared: D1PreparedStatement & { _runSync(): D1Result } = {
        bind(...values: unknown[]): D1PreparedStatement {
          bound = values.map(normalizeParam);
          return prepared;
        },
        async first<T = unknown>(colName?: string): Promise<T | null> {
          wrapper.queryCount += 1;
          const row = stmt.get(...bound);
          if (!row) {
            return null;
          }
          if (colName !== undefined) {
            return (row[colName] as T | undefined) ?? null;
          }
          return row as T;
        },
        async run<T = Record<string, unknown>>(): Promise<D1Result<T>> {
          return prepared._runSync() as D1Result<T>;
        },
        async all<T = Record<string, unknown>>(): Promise<D1Result<T>> {
          wrapper.queryCount += 1;
          if (isWriteQuery) {
            if (wrapper.failWrites) {
              throw new Error("D1 write limit exceeded");
            }
            const res = stmt.run(...bound);
            return buildResult<T>([], Number(res.changes));
          }
          const rows = stmt.all(...bound) as T[];
          return buildResult<T>(rows, 0);
        },
        raw: (async <T = unknown[]>(options?: { columnNames?: boolean }) => {
          wrapper.queryCount += 1;
          const rows = stmt.all(...bound);
          const values = rows.map((r) => Object.values(r) as unknown as T);
          if (options?.columnNames) {
            const cols = rows[0] ? Object.keys(rows[0]) : [];
            return [cols, ...values];
          }
          return values;
        }) as D1PreparedStatement["raw"],
        _runSync(): D1Result {
          wrapper.queryCount += 1;
          if (isWriteQuery && wrapper.failWrites) {
            throw new Error("D1 write limit exceeded");
          }
          const res = stmt.run(...bound);
          return buildResult([], Number(res.changes));
        },
      };
      return prepared;
    },

    async batch<T = unknown>(statements: D1PreparedStatement[]): Promise<D1Result<T>[]> {
      sqlite.exec("BEGIN");
      try {
        const out: D1Result<T>[] = [];
        for (const s of statements) {
          const internal = s as D1PreparedStatement & { _runSync?: () => D1Result<T> };
          if (internal._runSync) {
            out.push(internal._runSync());
          } else {
            out.push(await s.run<T>());
          }
        }
        sqlite.exec("COMMIT");
        return out;
      } catch (err) {
        sqlite.exec("ROLLBACK");
        throw err;
      }
    },

    async exec(query: string): Promise<D1ExecResult> {
      sqlite.exec(query);
      return { count: 1, duration: 0 };
    },

    withSession() {
      throw new Error("withSession not supported in sqlite test shim");
    },

    async dump(): Promise<ArrayBuffer> {
      return new ArrayBuffer(0);
    },
  };

  return wrapper;
}

import { t } from "./i18n";
import { useState, useRef, useEffect } from "react";
import { ChevronLeft, ChevronRight, Download } from "lucide-react";
import { api, url, formatNumber, formatBytes, Row } from "./api";
import { Code, ErrorBox, Modal } from "./components";
import type { SqlTab } from "./SqlWorkspace";
export function ResultGrid({ tab, result }: { tab: SqlTab; result: Row }) {
  const [rows, setRows] = useState<any[][]>(result.rows || []),
    [offset, setOffset] = useState(0),
    [loading, setLoading] = useState(false),
    [error, setError] = useState(""),
    [cell, setCell] = useState<string | null>(null);
  const offsets = useRef<number[]>([]);
  const limit = 200;
  async function page(next: number) {
    setLoading(true);
    try {
      const data = await api<Row>(
        "/sql/" +
          tab.id +
          "/results/" +
          result.id +
          "?" +
          new URLSearchParams({ offset: String(next), limit: String(limit) }),
      );
      if (next > offset) offsets.current.push(offset);
      else if (next < offset) offsets.current.pop();
      setRows(data.rows);
      setOffset(next);
      setError("");
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoading(false);
    }
  }
  useEffect(() => {
    if (!rows.length && result.rowCount > 0) void page(0);
  }, [result.id]);
  return (
    <>
      <ErrorBox error={error} />
      {result.truncated && (
        <div className="sql-warning">
          {t("Ergebnis begrenzt:") + " "}
          {formatNumber(result.rowCount)}{" "}
          {t(
            "Zeilen gespeichert. Für weitere Daten das Abfragelimit oder die Abfrage anpassen.",
          ) + " "}
        </div>
      )}
      {result.cellTruncated && (
        <div className="sql-warning">
          {t(
            "Mindestens ein Zellwert wurde am konfigurierten Größenlimit abgeschnitten. Dies gilt auch für den CSV-Export.",
          ) + " "}
        </div>
      )}
      <div className="result-grid table-scroll">
        <table>
          <thead>
            <tr>
              <th>#</th>
              {result.columns.map((col: Row, i: number) => (
                <th key={i}>
                  <strong>{col.name}</strong>
                  <small>{col.type}</small>
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row, index) => (
              <tr key={index}>
                <td className="row-number">{offset + index + 1}</td>
                {row.map((value, i) => (
                  <td
                    key={i}
                    className={value === null ? "null-value" : ""}
                    onDoubleClick={() =>
                      setCell(value === null ? "NULL" : String(value))
                    }
                    title={value === null ? t("NULL") : String(value)}
                  >
                    {value === null ? t("NULL") : String(value)}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
        {!rows.length && (
          <div className="zero-rows">{t("Abfrage erfolgreich · 0 Zeilen")}</div>
        )}
      </div>
      <div className="result-footer">
        <span>
          {formatNumber(result.rowCount)} {t("Zeilen ·") + " "}
          {result.columns.length} {t("Spalten ·") + " "}
          {formatBytes(result.bytes)}
        </span>
        <div>
          <button
            className="icon-button"
            disabled={loading || offset === 0}
            onClick={() =>
              page(offsets.current[offsets.current.length - 1] ?? 0)
            }
            aria-label={t("Vorherige Ergebnisse")}
          >
            <ChevronLeft size={16} />
          </button>
          <span>
            {offset + Math.min(1, result.rowCount)}–
            {Math.min(offset + rows.length, result.rowCount)}
          </span>
          <button
            className="icon-button"
            disabled={loading || offset + rows.length >= result.rowCount}
            onClick={() => page(offset + rows.length)}
            aria-label={t("Weitere Ergebnisse")}
          >
            <ChevronRight size={16} />
          </button>
        </div>
      </div>
      {cell !== null && (
        <Modal title={t("Zellinhalt")} onClose={() => setCell(null)} wide>
          <Code value={cell} />
          <div className="modal-actions">
            <button
              className="button"
              onClick={() => navigator.clipboard.writeText(cell)}
            >
              {t("Kopieren") + " "}
            </button>
          </div>
        </Modal>
      )}
    </>
  );
}
export function CsvModal({
  tab,
  result,
  onClose,
}: {
  tab: SqlTab;
  result: Row;
  onClose: () => void;
}) {
  const [separator, setSeparator] = useState(";"),
    [encoding, setEncoding] = useState("UTF-8"),
    [bom, setBom] = useState(true),
    [header, setHeader] = useState(true),
    [safe, setSafe] = useState(true),
    [nullText, setNullText] = useState(""),
    [scope, setScope] = useState("all"),
    [datePattern, setDatePattern] = useState(""),
    [timestampPattern, setTimestampPattern] = useState("");
  const href = url("/sql/" + tab.id + "/results/" + result.id + "/csv", {
    separator,
    encoding,
    bom,
    header,
    safe,
    null: nullText,
    scope,
    datePattern,
    timestampPattern,
  });
  return (
    <Modal title={t("Ergebnis als CSV exportieren")} onClose={onClose}>
      <div className="form-grid two">
        <label>
          {t("Umfang") + " "}
          <select value={scope} onChange={(e) => setScope(e.target.value)}>
            <option value="all">
              {t("Alle gespeicherten Zeilen (")}
              {result.rowCount})
            </option>
            <option value="preview">
              {t("Erste Ergebnisvorschau (") + " "}
              {result.previewCount ?? result.rows.length})
            </option>
          </select>
        </label>
        <label>
          {t("Trennzeichen") + " "}
          <select
            value={separator}
            onChange={(e) => setSeparator(e.target.value)}
          >
            <option value=";">{t("Semikolon")}</option>
            <option value=",">{t("Komma")}</option>
            <option value={"\t"}>{t("Tabulator")}</option>
            <option value="|">{t("Pipe")}</option>
          </select>
        </label>
        <label>
          {t("Zeichensatz") + " "}
          <select
            value={encoding}
            onChange={(e) => setEncoding(e.target.value)}
          >
            <option>{t("UTF-8")}</option>
            <option>{t("UTF-16LE")}</option>
            <option>{t("windows-1252")}</option>
          </select>
        </label>
        <label>
          {t("NULL-Darstellung") + " "}
          <input
            value={nullText}
            onChange={(e) => setNullText(e.target.value)}
            placeholder={t("Leer")}
          />
        </label>
        <label>
          {t("Datumsformat") + " "}
          <input
            value={datePattern}
            onChange={(e) => setDatePattern(e.target.value)}
            placeholder={t("Original (z. B. dd.MM.yyyy)")}
          />
        </label>
        <label>
          {t("Zeitstempelformat") + " "}
          <input
            value={timestampPattern}
            onChange={(e) => setTimestampPattern(e.target.value)}
            placeholder={t("Original (z. B. dd.MM.yyyy HH:mm:ss)")}
          />
        </label>
        <label className="check">
          <input
            type="checkbox"
            checked={header}
            onChange={(e) => setHeader(e.target.checked)}
          />
          {t("Spaltennamen") + " "}
        </label>
        <label className="check">
          <input
            type="checkbox"
            checked={bom}
            onChange={(e) => setBom(e.target.checked)}
          />
          {t("Byte Order Mark") + " "}
        </label>
        <label className="check full">
          <input
            type="checkbox"
            checked={safe}
            onChange={(e) => setSafe(e.target.checked)}
          />
          {t("Formelanfänge für Tabellenkalkulationen entschärfen") + " "}
        </label>
      </div>
      <p className="modal-description">
        {t(
          "Der Export verwendet das gespeicherte Ergebnis. Die SQL-Abfrage wird dafür nicht erneut ausgeführt.",
        ) + " "}
        {result.truncated ? t(" Das Ergebnis ist begrenzt.") : ""}
      </p>
      <div className="modal-actions">
        <a className="button primary" href={href} download="jerry-result.csv">
          <Download size={15} />
          {t("CSV herunterladen") + " "}
        </a>
      </div>
    </Modal>
  );
}

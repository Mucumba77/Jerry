import { useEffect, useRef } from "react";
import { EditorState } from "@codemirror/state";
import {
  EditorView,
  keymap,
  lineNumbers,
  highlightActiveLine,
  highlightActiveLineGutter,
  drawSelection,
} from "@codemirror/view";
import {
  defaultKeymap,
  history,
  historyKeymap,
  indentWithTab,
} from "@codemirror/commands";
import {
  sql,
  PostgreSQL,
  MySQL,
  MSSQL,
  PLSQL,
  StandardSQL,
  keywordCompletionSource,
} from "@codemirror/lang-sql";
import { autocompletion, completionKeymap } from "@codemirror/autocomplete";
import { sqlCompletionSource, type CompletionCatalog } from "./sqlCompletion";
import {
  bracketMatching,
  syntaxHighlighting,
  HighlightStyle,
} from "@codemirror/language";
import { tags } from "@lezer/highlight";

export default function Editor({
  value,
  onChange,
  onExecute,
  onExecuteAll,
  dialect = "standard",
  catalog,
}: {
  value: string;
  onChange: (value: string) => void;
  onExecute: (sql: string, cursor?: number) => void;
  onExecuteAll: () => void;
  dialect?: string;
  catalog: CompletionCatalog;
}) {
  const element = useRef<HTMLDivElement>(null),
    view = useRef<EditorView | null>(null);
  const callbacks = useRef({ onChange, onExecute, onExecuteAll });
  callbacks.current = { onChange, onExecute, onExecuteAll };
  const completionCatalog = useRef(catalog);
  completionCatalog.current = catalog;
  useEffect(() => {
    if (!element.current) return;
    const language =
      dialect === "postgresql"
        ? PostgreSQL
        : dialect === "mysql" || dialect === "mariadb"
          ? MySQL
          : dialect === "sqlserver"
            ? MSSQL
            : dialect === "oracle"
              ? PLSQL
              : StandardSQL;
    view.current = new EditorView({
      parent: element.current,
      state: EditorState.create({
        doc: value,
        extensions: [
          lineNumbers(),
          highlightActiveLine(),
          highlightActiveLineGutter(),
          drawSelection(),
          history(),
          bracketMatching(),
          sql({ dialect: language }),
          autocompletion({
            override: [
              keywordCompletionSource(language, true),
              sqlCompletionSource(() => completionCatalog.current),
            ],
          }),
          syntaxHighlighting(
            HighlightStyle.define([
              {
                tag: tags.keyword,
                color: "var(--sql-keyword)",
                fontWeight: "600",
              },
              { tag: tags.string, color: "var(--sql-string)" },
              { tag: tags.comment, color: "var(--muted)", fontStyle: "italic" },
              { tag: tags.number, color: "var(--sql-number)" },
              { tag: tags.operator, color: "var(--accent-text)" },
            ]),
          ),
          keymap.of([
            {
              key: "Mod-Enter",
              run: (view) => {
                const selected = view.state.selection.main;
                callbacks.current.onExecute(
                  selected.empty
                    ? view.state.doc.toString()
                    : view.state.sliceDoc(selected.from, selected.to),
                  selected.empty ? selected.head : undefined,
                );
                return true;
              },
            },
            {
              key: "Mod-Shift-Enter",
              run: () => {
                callbacks.current.onExecuteAll();
                return true;
              },
            },
            ...defaultKeymap,
            ...historyKeymap,
            ...completionKeymap,
            indentWithTab,
          ]),
          EditorView.updateListener.of((update) => {
            if (update.docChanged)
              callbacks.current.onChange(update.state.doc.toString());
          }),
          EditorView.theme({
            "&": {
              height: "100%",
              fontSize: "13px",
              backgroundColor: "var(--surface)",
              color: "var(--text)",
            },
            ".cm-scroller": {
              fontFamily: '"Cascadia Code",Consolas,monospace',
              overflow: "auto",
            },
            ".cm-content": { padding: "20px 0" },
            ".cm-line": { padding: "0 22px" },
            ".cm-gutters": {
              backgroundColor: "var(--surface)",
              color: "var(--muted)",
              border: "none",
              paddingRight: "10px",
            },
            ".cm-activeLine": { backgroundColor: "var(--subtle)" },
            ".cm-activeLineGutter": { backgroundColor: "var(--subtle)" },
            ".cm-cursor": { borderLeftColor: "var(--text)" },
            ".cm-selectionBackground": {
              backgroundColor: "var(--editor-selection)!important",
            },
            ".cm-tooltip": {
              backgroundColor: "var(--surface)",
              color: "var(--text)",
              border: "1px solid var(--line)",
            },
            "&.cm-focused": { outline: "none" },
          }),
          EditorView.contentAttributes.of({ "aria-label": "SQL-Editor" }),
        ],
      }),
    });
    return () => {
      view.current?.destroy();
      view.current = null;
    };
  }, [dialect]);
  useEffect(() => {
    const editor = view.current;
    if (editor && value !== editor.state.doc.toString())
      editor.dispatch({
        changes: { from: 0, to: editor.state.doc.length, insert: value },
      });
  }, [value]);
  return <div className="sql-editor" ref={element} />;
}

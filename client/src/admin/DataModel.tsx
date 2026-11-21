import { Card } from "../components/ui";
import { DirectionTag, useCatalog } from "./common";

/** What MedsetGo needs from any customer's systems — the target of every mapping. */
export default function DataModel() {
  const catalog = useCatalog();
  return (
    <>
      <div className="topbar">
        <div>
          <h1>Data model</h1>
          <div className="topbar-sub">
            Everything MedsetGo needs from a customer's systems. Each customer's APIs are mapped onto these fields;
            nothing past this line ever sees a MATNR or a KUNNR.
          </div>
        </div>
      </div>
      <div className="content">
        <div className="entity-index">
          {catalog.entities.map((e) => (
            <a key={e.name} href={`#entity-${e.name}`} className="chip">
              {e.label}
            </a>
          ))}
        </div>
        {catalog.entities.map((e) => (
          <div id={`entity-${e.name}`} key={e.name}>
            <Card
              title={
                <span className="row">
                  {e.label} <DirectionTag direction={e.direction} />
                  <span className="tag">{e.capability.replace("_", " ")}</span>
                </span>
              }
              subtitle={e.description}
              flush
            >
              <table>
                <thead>
                  <tr>
                    <th>Field</th>
                    <th>Type</th>
                    <th>Required</th>
                    <th>Default</th>
                    <th>Meaning</th>
                    <th>Recognised source names</th>
                  </tr>
                </thead>
                <tbody>
                  {e.fields.map((f) => (
                    <tr key={f.name}>
                      <td>
                        <div className="mono">{f.name}</div>
                        <div className="faint">{f.label}</div>
                      </td>
                      <td>
                        <span className="tag">{f.type}</span>
                        {f.allowedValues.length > 0 && <div className="faint mono">{f.allowedValues.join(" | ")}</div>}
                      </td>
                      <td>{f.required ? <span className="pill danger">required</span> : <span className="faint">optional</span>}</td>
                      <td className="mono muted">{f.defaultValue ?? "—"}</td>
                      <td className="muted">{f.description}</td>
                      <td className="faint mono wrap-cell">{f.synonyms.slice(0, 6).join(", ")}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {e.direction === "OUTBOUND" && (
                <div className="card-foot">
                  <span className="faint">
                    Fields above are read from the system's <strong>response</strong>. A request body template can use:{" "}
                  </span>
                  <span className="mono">{e.requestFields.map((r) => `{{${r}}}`).join("  ")}</span>
                </div>
              )}
              {e.direction === "INBOUND" && (
                <div className="card-foot faint">
                  Records are identified by <span className="mono">{e.keyFields.join(" + ")}</span>.
                </div>
              )}
            </Card>
          </div>
        ))}
      </div>
    </>
  );
}

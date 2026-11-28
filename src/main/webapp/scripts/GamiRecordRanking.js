document.addEventListener("DOMContentLoaded", async function () {
    const status = document.getElementById("gamirecord-ranking-status");
    if (!status) return;
    const table = document.getElementById("gamirecord-ranking-table");
    const rows = document.getElementById("gamirecord-ranking-rows");
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 10000);
    try {
        const response = await fetch(status.dataset.queryUrl, {
            credentials: "same-origin", cache: "no-store", signal: controller.signal
        });
        if (!response.ok) throw new Error("Ranking request failed");
        const result = await response.json();
        const data = result.data;
        if (result.status !== "ok" || !data || typeof data.text !== "string" ||
                !["AVAILABLE", "EMPTY", "DISABLED", "MISSING_PROJECT", "MISSING_CONFIGURATION", "UNAVAILABLE"].includes(data.state) ||
            !Array.isArray(data.entries) || data.entries.length > 10 ||
            (data.state === "AVAILABLE" ? data.entries.length === 0 : data.entries.length !== 0)) {
            throw new Error("Invalid ranking response");
        }
        const fragment = document.createDocumentFragment();
        data.entries.forEach((entry, index) => {
            if (entry.position !== index + 1 || typeof entry.name !== "string" ||
                typeof entry.points !== "number" || !Number.isFinite(entry.points) || entry.points < 0) {
                throw new Error("Invalid ranking entry");
            }
            const row = document.createElement("tr");
            [entry.position, entry.name, entry.points].forEach(value => {
                const cell = document.createElement("td");
                cell.textContent = String(value);
                row.appendChild(cell);
            });
            fragment.appendChild(row);
        });
        rows.replaceChildren(fragment);
        table.hidden = data.state !== "AVAILABLE";
        status.textContent = data.text;
        status.dataset.state = data.state;
    } catch (error) {
        rows.replaceChildren();
        table.hidden = true;
        status.textContent = "GamiRecord project ranking unavailable";
        status.dataset.state = "UNAVAILABLE";
    } finally {
        clearTimeout(timeout);
    }
});

document.addEventListener("DOMContentLoaded", function () {
    const section = document.getElementById("gamirecord-badges");
    if (!section) return;
    const status = document.getElementById("gamirecord-badges-status");
    const list = document.getElementById("gamirecord-badges-list");
    let controller;
    let generation = 0;
    document.addEventListener("gamekins:project-selected", async function (event) {
        const current = ++generation;
        if (controller) controller.abort();
        list.replaceChildren();
        const project = event.detail.projectName;
        if (!project) {
            status.textContent = "Select a project to load GamiRecord badges";
            status.dataset.state = "MISSING_CONFIGURATION";
            return;
        }
        status.textContent = "Loading...";
        status.dataset.state = "LOADING";
        controller = new AbortController();
        const requestController = controller;
        const timeout = setTimeout(() => requestController.abort(), 10000);
        try {
            const response = await fetch(section.dataset.queryUrl + "?projectName=" + encodeURIComponent(project), {
                credentials: "same-origin", cache: "no-store", signal: requestController.signal
            });
            if (!response.ok) throw new Error("Badges request failed");
            const result = await response.json();
            const data = result.data;
            if (result.status !== "ok" || !data || typeof data.text !== "string" ||
                !["AVAILABLE", "EMPTY", "DISABLED", "MISSING_CONFIGURATION", "MISSING_EMAIL", "UNAVAILABLE", "NOT_PARTICIPANT"].includes(data.state) ||
                !Array.isArray(data.badges) ||
                (data.state === "AVAILABLE" ? data.badges.length === 0 : data.badges.length !== 0)) {
                throw new Error("Invalid badges response");
            }
            const fragment = document.createDocumentFragment();
            data.badges.forEach(badge => {
                if (typeof badge.badgeIri !== "string" ||
                    (badge.name != null && typeof badge.name !== "string") ||
                    (badge.description != null && typeof badge.description !== "string") ||
                    (badge.earnedAt != null && (typeof badge.earnedAt !== "string" || !Number.isFinite(Date.parse(badge.earnedAt))))) {
                    throw new Error("Invalid badge");
                }
                const item = document.createElement("li");
                item.className = "mb-3";
                const symbol = document.createElement("span");
                symbol.textContent = "\u25C6 ";
                symbol.setAttribute("aria-hidden", "true");
                item.appendChild(symbol);
                const name = document.createElement("strong");
                name.textContent = badge.name || "GamiRecord badge";
                item.appendChild(name);
                if (badge.description) {
                    const description = document.createElement("div");
                    description.textContent = badge.description;
                    item.appendChild(description);
                }
                if (badge.earnedAt) {
                    const time = document.createElement("time");
                    time.dateTime = badge.earnedAt;
                    time.textContent = "Awarded: " + badge.earnedAt;
                    item.appendChild(time);
                }
                // No image URL is supplied by the API; no external resource or badge IRI is loaded.
                fragment.appendChild(item);
            });
            if (current !== generation) return;
            list.replaceChildren(fragment);
            status.textContent = data.text;
            status.dataset.state = data.state;
        } catch (error) {
            if (current !== generation) return;
            status.textContent = "GamiRecord badges unavailable";
            status.dataset.state = "UNAVAILABLE";
        } finally {
            clearTimeout(timeout);
        }
    });
});

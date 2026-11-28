document.addEventListener("DOMContentLoaded", function () {
    const cells = Array.from(document.querySelectorAll(".gamirecord-points"));
    let next = 0;

    async function loadNext() {
        while (next < cells.length) {
            const cell = cells[next++];
            const controller = new AbortController();
            const timeout = setTimeout(() => controller.abort(), 10000);
            try {
                const response = await fetch(cell.dataset.queryUrl + "?userId=" + encodeURIComponent(cell.dataset.userId), {
                    credentials: "same-origin", cache: "no-store", signal: controller.signal
                });
                if (!response.ok) throw new Error("Points request failed");
                const result = await response.json();
                if (result.status !== "ok" || !result.data || typeof result.data.text !== "string") {
                    throw new Error("Invalid points response");
                }
                cell.textContent = result.data.text;
                cell.dataset.state = result.data.state;
            } catch (error) {
                cell.textContent = "Unavailable";
                cell.dataset.state = "UNAVAILABLE";
            } finally {
                clearTimeout(timeout);
            }
        }
    }

    // Bounded concurrency keeps a large local leaderboard from flooding the controller or GamiRecord.
    for (let worker = 0; worker < Math.min(4, cells.length); worker++) loadNext();
});

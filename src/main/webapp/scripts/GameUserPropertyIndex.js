document.addEventListener("DOMContentLoaded", function () {
    const projects = document.getElementById("projects");
    const link = document.getElementById("projectLink");
    if (!projects || !link) return;
    function selectProject() {
        const project = projects.value;
        link.hidden = !project;
        if (project) {
            link.href = projects.dataset.jobBaseUrl + project.split("/").map(encodeURIComponent).join("/job/") + "/leaderboard/";
        } else {
            link.removeAttribute("href");
        }
        document.dispatchEvent(new CustomEvent("gamekins:project-selected", {detail: {projectName: project}}));
    }
    projects.addEventListener("change", selectProject);
    selectProject();
});

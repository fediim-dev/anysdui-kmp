// Live gallery: each `.live-gallery` shows a clip until its button is clicked; only then is
// the viewer (the Wasm app) requested. Nothing is fetched before the click.
const VIEWER_ORIGIN = "http://localhost:8080";

document$.subscribe(() => {
  document.querySelectorAll(".live-gallery[data-gallery-id]").forEach((box) => {
    const button = box.querySelector("button");
    if (!button || button.dataset.wired) return;
    button.dataset.wired = "true";
    button.addEventListener("click", () => {
      const frame = document.createElement("iframe");
      frame.loading = "lazy";
      frame.title = `Live ${box.dataset.galleryId} gallery entry`;
      frame.src = `${VIEWER_ORIGIN}/?gallery=${encodeURIComponent(box.dataset.galleryId)}`;
      box.querySelector("video")?.replaceWith(frame);
      button.remove();
    });
  });
});

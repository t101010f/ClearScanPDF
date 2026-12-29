// المظهر (داكن / فاتح / حسب النظام) ولون التمييز
import { settings } from "./settings.js";

export function applyTheme() {
  const s = settings();
  const dark = s.themeMode === "DARK" || (s.themeMode === "SYSTEM" && matchMedia("(prefers-color-scheme: dark)").matches);
  const root = document.documentElement;
  root.dataset.theme = dark ? "dark" : "light";
  root.style.setProperty("--accent", s.accentColor);
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) meta.content = dark ? "#000000" : "#f2f2f2";
}
matchMedia("(prefers-color-scheme: dark)").addEventListener("change", applyTheme);

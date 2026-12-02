/** Displays CoffeeMud's permitted tactical snapshots alongside the Siplet feed. */
window.TacticalPanel = (() => {
	const frameName = "TACTICAL_ENCOUNTER";
	const views = new WeakMap();

	function frame(win) {
		return win.mxp.getFrameMap()[frameName];
	}

	function clear(win) {
		views.delete(win);
		if (frame(win))
			win.mxp.closeFrame(frameName);
	}

	function updateMap(map, text) {
		const lines = text.split("\n");
		const rows = document.createDocumentFragment();
		for (const [index, line] of lines.entries()) {
			const row = document.createElement("span");
			row.style.display = "block";

			// An edge belongs between tile rows and needs very little vertical space.
			if (/^ +[-=][ -=]*$/.test(line))
				row.style.lineHeight = "0.35";
			else if (!line)
				row.style.minHeight = "1.35em";
			row.textContent = index < lines.length - 1 ? line + "\n" : line;
			rows.appendChild(row);
		}
		map.replaceChildren(rows);
	}

	function draw(win, text) {
		const stacked = window.innerWidth < 900;
		const align = stacked ? "TOP" : "RIGHT";
		let panel = frame(win);

		// Reopen the frame when switching between the stacked and side layouts.
		if (panel && panel.dataset.tacticalAlign !== align) {
			win.mxp.closeFrame(frameName);
			panel = null;
		}

		if (!panel) {
			const dimensions = stacked ? "WIDTH=100% HEIGHT=42%" : "WIDTH=40% HEIGHT=100%";
			win.process('<FRAME NAME="' + frameName + '" ACTION=OPEN INTERNAL ALIGN=' + align
				+ ' ' + dimensions + ' SCROLLING=YES>');
			panel = frame(win);
			if (!panel)
				return;

			panel.dataset.tacticalAlign = align;
			const content = panel.firstElementChild || panel;
			content.setAttribute("role", "region");
			content.setAttribute("aria-label", "Tactical map");
			content.removeAttribute("aria-live");

			const map = document.createElement("pre");
			map.className = "tactical-map";
			map.style.cssText = "margin:0;padding:0.65em;white-space:pre;font:inherit;font-family:monospace;line-height:1.35;";
			content.appendChild(map);
		}

		const map = panel.querySelector(".tactical-map");
		if (map.textContent !== text)
			updateMap(map, text);
	}

	window.gmcpPackages.push({
		name: "Tactical",
		lname: "tactical.",
		version: "1",
		snapshot(win, message) {
			if (message && message.active === false)
				clear(win);
			else if (message && message.active === true && typeof message.text === "string") {
				views.set(win, message.text);
				draw(win, message.text);
			}
		}
	});

	return {
		clear,
		resize(win) {
			if (views.has(win))
				draw(win, views.get(win));
		}
	};
})();

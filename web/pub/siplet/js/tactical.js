/** Displays CoffeeMud's permitted tactical snapshots alongside the Siplet feed. */
window.TacticalPanel = (() => {
	const frameName = "TACTICAL_ENCOUNTER";
	const views = new WeakMap();
	const rendered = new WeakMap();

	function frame(win) {
		return win.mxp.getFrameMap()[frameName];
	}

	function clear(win) {
		views.delete(win);
		if (frame(win))
			win.mxp.closeFrame(frameName);
	}

	function updateTextMap(map, text) {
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

	function drawBoard(board) {
		const grid = document.createElement("div");
		grid.className = "tactical-grid";
		grid.style.gridTemplateColumns = "var(--axis) repeat(" + board.columns.length + ", var(--tile))";
		grid.style.gridTemplateRows = "var(--axis) repeat(" + board.rows.length + ", var(--tile))";
		grid.appendChild(document.createElement("span"));

		function cell(label, className) {
			const item = document.createElement("span");
			item.textContent = label;
			item.className = className;
			grid.appendChild(item);
			return item;
		}

		for (const label of board.columns)
			cell(label, "tactical-coordinate");
		for (const [row, tiles] of board.rows.entries()) {
			cell(row + 1, "tactical-coordinate");
			for (const [column, marker] of Array.from(tiles).entries()) {
				const tile = cell(marker, marker === " " ? "" : "tactical-tile");
				const color = board.colors && board.colors[marker];
				if (color === "blue" || color === "orange") {
					const glyph = document.createElement("span");
					glyph.textContent = marker;
					glyph.className = "tactical-glyph-" + color;
					tile.replaceChildren(glyph);
				}
				if (marker !== " ")
					tile.title = board.columns[column] + (row + 1);
			}
		}

		for (const [kind, edges] of [["wall", board.walls], ["door", board.doors]]) {
			for (const [column, row, vertical] of edges) {
				const edge = document.createElement("span");
				const axis = vertical ? "vertical" : "horizontal";
				edge.className = "tactical-edge " + axis + " " + kind;
				edge.dataset.edge = axis + ":" + column + ":" + row;
				edge.style.left = "calc(var(--axis) + var(--tile) * " + Number(column) + ")";
				edge.style.top = "calc(var(--axis) + var(--tile) * " + Number(row) + ")";
				edge.setAttribute("aria-hidden", "true");
				grid.appendChild(edge);
			}
		}
		return grid;
	}

	function renderMap(map, message) {
		if (rendered.get(map) === message)
			return;
		rendered.set(map, message);

		if (!message.board) {
			const plain = document.createElement("pre");
			plain.className = "tactical-text-map";
			updateTextMap(plain, message.text);
			map.replaceChildren(plain);
			return;
		}

		const heading = document.createElement("pre");
		heading.textContent = message.heading;
		const details = document.createElement("pre");
		details.textContent = message.legend + "\n\n" + message.details;
		map.replaceChildren(heading, drawBoard(message.board), details);
	}

	function draw(win, message) {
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

			const map = document.createElement("div");
			map.className = "tactical-display tactical-map";
			content.appendChild(map);
		}

		renderMap(panel.querySelector(".tactical-map"), message);
	}

	window.gmcpPackages.push({
		name: "Tactical",
		lname: "tactical.",
		version: "1",
		snapshot(win, message) {
			if (message && message.active === false)
				clear(win);
			else if (message && message.active === true && typeof message.text === "string") {
				views.set(win, message);
				draw(win, message);
			}
		}
	});

	window.gmcpPackages.push({
		name: "TacticalBoard",
		lname: "tacticalboard.",
		version: "1",
		survey(win, message) {
			if (!message || !message.board)
				return;
			win.flushWindow();
			const scroll = win.isAtBottom(-10);
			const map = document.createElement("div");
			map.className = "tactical-display tactical-survey";
			renderMap(map, message);
			win.flushNode(map, message.board.rows.length + 3 + message.details.split("\n").length);
			if (scroll)
				win.scrollToBottom(win.window, 0);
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

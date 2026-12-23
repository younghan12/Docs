private fun scrollByOneScreenPage(forward: Boolean) {
        if (pages.isEmpty()) return
        val lm = rvPages.layoutManager as? LinearLayoutManager ?: return

        val topLimit = rvPages.paddingTop
        val bottomLimit = (rvPages.height - rvPages.paddingBottom).coerceAtLeast(topLimit + 200)
        val visibleHeight = (bottomLimit - topLimit).coerceAtLeast(200)

        val dy = if (forward) {
            findNextAnchorDelta(lm, topLimit, bottomLimit)
                ?: (visibleHeight * 0.85f).toInt()
        } else {
            findPrevAnchorDelta(lm, topLimit, bottomLimit)
                ?: -(visibleHeight * 0.85f).toInt()
        }

        if (dy != 0) {
            rvPages.stopScroll()
            rvPages.scrollBy(0, dy)
            uiHandler.postDelayed({ updatePageIndicator() }, 80L)
        }
    }

    private fun findNextAnchorDelta(
        lm: LinearLayoutManager,
        topLimit: Int,
        bottomLimit: Int
    ): Int? {
        for (i in lm.childCount - 1 downTo 0) {
            val child = lm.getChildAt(i) ?: continue
            val holder = rvPages.getChildViewHolder(child) as? PageAdapter.PageHolder ?: continue
            if (child.top >= bottomLimit || child.bottom <= topLimit) continue

            val tv = holder.tv
            val layout = tv.layout ?: continue
            val tvTopInRv = child.top + tv.paddingTop
            val contentBottom = tvTopInRv + layout.height
            val effectiveBottom = minOf(bottomLimit, contentBottom)
            val localBottom = (effectiveBottom - tvTopInRv - 1)
                .coerceIn(0, (layout.height - 1).coerceAtLeast(0))

            var line = layout.getLineForVertical(localBottom)
            while (line > 0 && tvTopInRv + layout.getLineBottom(line) > bottomLimit) {
                line--
            }

            val anchorLineTop = tvTopInRv + layout.getLineTop(line)
            val delta = anchorLineTop - topLimit
            if (delta > 16) return delta
        }
        return null
    }

    private fun findPrevAnchorDelta(
        lm: LinearLayoutManager,
        topLimit: Int,
        bottomLimit: Int
    ): Int? {
        for (i in 0 until lm.childCount) {
            val child = lm.getChildAt(i) ?: continue
            val holder = rvPages.getChildViewHolder(child) as? PageAdapter.PageHolder ?: continue
            if (child.bottom <= topLimit || child.top >= bottomLimit) continue

            val tv = holder.tv
            val layout = tv.layout ?: continue
            val tvTopInRv = child.top + tv.paddingTop
            val localTop = (topLimit - tvTopInRv)
                .coerceIn(0, (layout.height - 1).coerceAtLeast(0))

            val line = layout.getLineForVertical(localTop)
            val anchorLineBottom = tvTopInRv + layout.getLineBottom(line)
            val delta = anchorLineBottom - bottomLimit
            val maxStep = (bottomLimit - topLimit).coerceAtLeast(200)
            if (delta < -16) return delta.coerceAtLeast(-maxStep)
        }
        return null
    }

private fun scrollByOneScreenPage(forward: Boolean) {
        if (pages.isEmpty()) return
        val lm = rvPages.layoutManager as? LinearLayoutManager ?: return

        val topLimit = rvPages.paddingTop
        val bottomLimit = (rvPages.height - rvPages.paddingBottom).coerceAtLeast(topLimit + 200)
        val visibleHeight = (bottomLimit - topLimit).coerceAtLeast(200)

        val dy = if (forward) {
            findNextAnchorDelta(lm, topLimit, bottomLimit)
                ?: (visibleHeight * 0.92f).toInt()
        } else {
            findPrevAnchorDelta(lm, topLimit, bottomLimit)
                ?: -(visibleHeight * 0.92f).toInt()
        }

        if (dy != 0) {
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
            if (child.top < bottomLimit && child.bottom > topLimit) {
                val tv = holder.tv
                val layout = tv.layout ?: continue
                val contentBottom = child.top + tv.paddingTop + layout.height
                val effectiveBottom = minOf(bottomLimit, contentBottom)
                val localBottom = (effectiveBottom - child.top - tv.paddingTop)
                    .coerceIn(0, (layout.height - 1).coerceAtLeast(0))

                val line = layout.getLineForVertical(localBottom)
                val safeLine = if (child.top + tv.paddingTop + layout.getLineBottom(line) > bottomLimit && line > 0) {
                    line - 1
                } else {
                    line
                }
                val lastLineTopInRv = child.top + tv.paddingTop + layout.getLineTop(safeLine)
                val delta = lastLineTopInRv - topLimit
                if (delta > 20) return delta
            }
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
            if (child.bottom > topLimit && child.top < bottomLimit) {
                val tv = holder.tv
                val layout = tv.layout ?: continue
                val localTop = (topLimit - child.top - tv.paddingTop)
                    .coerceIn(0, (layout.height - 1).coerceAtLeast(0))

                val line = layout.getLineForVertical(localTop)
                val firstLineBottomInRv = child.top + tv.paddingTop + layout.getLineBottom(line)
                val visibleSpan = (bottomLimit - topLimit).coerceAtLeast(200)
                val delta = firstLineBottomInRv - bottomLimit
                if (delta < -20) return delta.coerceAtLeast(-visibleSpan)
            }
        }
        return null
    }

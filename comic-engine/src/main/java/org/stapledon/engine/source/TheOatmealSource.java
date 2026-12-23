package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import org.stapledon.engine.downloader.TheOatmealDownloaderStrategy;

/**
 * The Oatmeal, whose comics come without a schedule and are numbered in the order the site lists them.
 */
@Component
public class TheOatmealSource extends SingleComicSource {

    public TheOatmealSource(TheOatmealDownloaderStrategy downloader) {
        super(downloader, TheOatmealDownloaderStrategy.SOURCE_IDENTIFIER, "The Oatmeal", "Matthew Inman", "https://theoatmeal.com/", StartInfo.ofStripNumber(1));
    }
}

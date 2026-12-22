"""Lets yt-dlp use post details that the app already read through its built-in browser.

Instagram turns away anything that doesn't connect like a real browser, and the add-on yt-dlp uses for
that doesn't exist on Android. The app opens the post in its own browser instead and passes the answer on.
"""
import json

from yt_dlp.extractor.instagram import InstagramIE, InstagramStoryIE


def _load(ie):
    path = ie._configuration_arg('studio_file', [None], ie_key='instagram', casesense=True)[0]
    if not path:
        return None
    try:
        with open(path, encoding='utf-8') as f:
            return json.load(f)
    except (OSError, ValueError):
        return None


def _product(ie, item, code=None):
    try:
        info = ie._extract_product(item, video_id=code, get_comments=False)
    except TypeError:       # older yt-dlp
        info = ie._extract_product(item)
    if info.get('_type') == 'playlist':     # photos in a mixed post have nothing to download
        info['entries'] = [e for e in info.get('entries') or [] if e.get('formats')]
    return info


def _empty(info):
    return not (info.get('entries') if info.get('_type') == 'playlist' else info.get('formats'))


class _StudioInstagramIE(InstagramIE, plugin_name='studio'):
    def _real_initialize(self):
        if not _load(self):
            super()._real_initialize()

    def _real_extract(self, url):
        data = _load(self)
        code = self._match_id(url)
        if not data or data.get('id') != code or not data.get('items'):
            return super()._real_extract(url)
        info = _product(self, data['items'][0], code)
        if _empty(info):
            self.raise_no_formats('There is no video in this post', expected=True)
        return info


class _StudioInstagramStoryIE(InstagramStoryIE, plugin_name='studio'):
    def _real_extract(self, url):
        data = _load(self)
        if not data or not data.get('story') or not data.get('items'):
            return super()._real_extract(url)
        videos = [i for i in (_product(self, item) for item in data['items']) if not _empty(i)]
        if not videos:
            self.raise_no_formats('There is no video in this post', expected=True)
        if len(videos) == 1:
            return videos[0]
        return self.playlist_result(videos, data['story'], data.get('title') or 'Story')

package com.vendora.common.response;

import java.util.List;

// Keyset paging for lists that grow without limit; nextCursor is null on the last page.
public record CursorResponse<T>(List<T> items, String nextCursor) {}

// Sales and stock reports (design ITER4 §1). A read model across modules: it may read the tables of other modules
// with read-only SQL, writes only daily_sales and daily_product_sales, and imports no class of another module.
package com.vendora.report;

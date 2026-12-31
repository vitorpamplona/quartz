/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.quartz.nip99Classifieds.shipping.tags

import com.vitorpamplona.quartz.nip99Classifieds.tags.PackageSizeTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.WeightTag

/** `["weight-min", <value>, <unit>]`: the lightest package a shipping option takes. */
object WeightMinTag {
    const val TAG_NAME = "weight-min"

    fun parse(tag: Array<String>): WeightTag? = WeightTag.parse(tag, TAG_NAME)

    fun assemble(weight: WeightTag) = WeightTag.assemble(weight.value, weight.unit, TAG_NAME)
}

/** `["weight-max", <value>, <unit>]`: the heaviest package a shipping option takes. */
object WeightMaxTag {
    const val TAG_NAME = "weight-max"

    fun parse(tag: Array<String>): WeightTag? = WeightTag.parse(tag, TAG_NAME)

    fun assemble(weight: WeightTag) = WeightTag.assemble(weight.value, weight.unit, TAG_NAME)
}

/** `["dim-min", <l>x<w>x<h>, <unit>]`: the smallest package a shipping option takes. */
object SizeMinTag {
    const val TAG_NAME = "dim-min"

    fun parse(tag: Array<String>): PackageSizeTag? = PackageSizeTag.parse(tag, TAG_NAME)

    fun assemble(size: PackageSizeTag) = PackageSizeTag.assemble(size.dimensions, size.unit, TAG_NAME)
}

/** `["dim-max", <l>x<w>x<h>, <unit>]`: the largest package a shipping option takes. */
object SizeMaxTag {
    const val TAG_NAME = "dim-max"

    fun parse(tag: Array<String>): PackageSizeTag? = PackageSizeTag.parse(tag, TAG_NAME)

    fun assemble(size: PackageSizeTag) = PackageSizeTag.assemble(size.dimensions, size.unit, TAG_NAME)
}

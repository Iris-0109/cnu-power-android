package com.cnu.dormpower.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CnuPowerClientTest {

  @Test
  fun parseQueryPowerHtml_extractsRemainUsagesAndPurchases() {
    val sample = """
      <p>[截止 2026/12/13 0:00:00]</p>
      <svg><text><tspan x="100" y="114">11</tspan></text></svg>
      <table>
        <tr><th>日期</th><th>电量</th><th>金额</th><th>收费员</th></tr>
        <tr><td>2026年11月16日 17:05:02</td><td>120</td><td>¥ 60.04</td><td>校园支付平台(新)</td></tr>
      </table>
      <script>
        var option = {
          xAxis: { data: ["2026-12-10","2026-12-11","2026-12-12"] },
          series: [{ name: '电量', type: 'line', data: [3.91,3.86,null] }]
        };
      </script>
    """.trimIndent()

    val parsed = CnuPowerClient.parseQueryPowerHtml(sample)
    assertEquals(11.0, parsed.remain!!, 0.001)
    assertEquals("2026/12/13 0:00:00", parsed.readingTime)
    assertEquals(3, parsed.dailyUsages.size)
    assertEquals(3.86, parsed.dailyUsages[1].kwh!!, 0.001)
    assertEquals(null, parsed.dailyUsages[2].kwh)
    assertEquals(1, parsed.purchases.size)
    assertEquals("11/16 17:05", parsed.purchases[0].time)
    assertEquals("120", parsed.purchases[0].kwh)
    assertEquals("¥60.04", parsed.purchases[0].amount)
  }

  @Test
  fun liveFetch_room512_returnsBothMeters() = runTest {
    val snapshot = CnuPowerClient.fetchDorm(RoomConfig())
    assertNotNull(snapshot.lighting)
    assertNotNull(snapshot.ac)
    assertTrue((snapshot.lighting?.dailyUsages?.size ?: 0) >= 20)
    assertTrue((snapshot.ac?.dailyUsages?.size ?: 0) >= 20)
    assertTrue((snapshot.lighting?.price ?: 0.0) > 0.1)
  }
}

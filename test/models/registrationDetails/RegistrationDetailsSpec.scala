/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package models.registrationDetails

import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec
import play.api.libs.json.*
import uk.gov.hmrc.disaaccount.models.registrationDetails.RegistrationDetails
import uk.gov.hmrc.disaaccount.models.registrationDetails.isaProducts.{IsaProduct, IsaProducts}
import utils.TestData

import java.time.Instant

class RegistrationDetailsSpec extends AnyWordSpec with Matchers with TestData {

  private val registration = Json.obj(
    "groupId"                      -> testGroupId,
    "enrolmentId"                  -> testJourneyData.enrolmentId,
    "isaProductsChangeUnderReview" -> false
  )

  "RegistrationDetails" should {
    "read ISA products and a Mongo timestamp when other ETMP sections are absent" in {
      val lastUpdated = Instant.parse("2026-11-24T10:00:00.123Z")
      val payload     = registration ++ Json.obj(
        "isaProducts" -> Json.obj("isaProducts" -> Json.arr("cashIsas"), "underReview" -> true),
        "lastUpdated" -> Json.obj("$date" -> Json.obj("$numberLong" -> lastUpdated.toEpochMilli.toString))
      )

      payload.as[RegistrationDetails] shouldBe RegistrationDetails(
        groupId = testGroupId,
        enrolmentId = testJourneyData.enrolmentId,
        isaProducts = Some(IsaProducts(Some(Seq(IsaProduct.CashIsas)), None, None, None, underReview = true)),
        lastUpdated = Some(lastUpdated)
      )
    }

    Seq(JsString("unsupported"), JsBoolean(true)).foreach { product =>
      s"reject $product as an ISA product and report the invalid field" in {
        val payload = registration ++ Json.obj(
          "isaProducts" -> Json.obj("isaProducts" -> Json.arr(product), "underReview" -> false)
        )

        payload.validate[RegistrationDetails] shouldBe JsError(
          (JsPath \ "isaProducts" \ "isaProducts")(0),
          "error.invalid"
        )
      }
    }
  }
}

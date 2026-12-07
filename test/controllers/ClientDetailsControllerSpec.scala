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

package controllers

import org.mockito.ArgumentMatchers.{any, eq as eqTo}
import org.mockito.Mockito.when
import play.api.libs.json.Json
import play.api.test.FakeRequest
import play.api.test.Helpers.*
import uk.gov.hmrc.auth.core.retrieve.EmptyRetrieval
import uk.gov.hmrc.disaaccount.controllers.ClientDetailsController
import uk.gov.hmrc.disaaccount.models.registrationDetails.RegistrationDetails
import uk.gov.hmrc.disaaccount.utils.Constants.*
import uk.gov.hmrc.http.UpstreamErrorResponse
import utils.UnitSpecBase

import scala.concurrent.Future

class ClientDetailsControllerSpec extends UnitSpecBase {

  private val controller = inject[ClientDetailsController]

  private def btaClientDetails() = {
    when(mockAuthConnector.authorise(any, eqTo(EmptyRetrieval))(any, any)).thenReturn(Future.successful(()))
    controller.bta(testZref)(
      FakeRequest(GET, s"/disa-account/client-details/business-tax-account/$testZref")
        .withHeaders("Authorization" -> "Bearer organisation-token")
    )
  }

  "ClientDetailsController.bta" should {
    "return a sparse registration and retain the ISA products review flag" in {
      val details = RegistrationDetails(
        testGroupId,
        testJourneyData.enrolmentId,
        isaProductsChangeUnderReview = true
      )
      when(mockEtmpConnector.getRegistrationDetails(eqTo(testZref))(any))
        .thenReturn(Future.successful(Right(details)))

      val result = btaClientDetails()

      status(result)        shouldBe OK
      contentAsJson(result) shouldBe Json.obj(
        "groupId"                      -> testGroupId,
        "enrolmentId"                  -> testJourneyData.enrolmentId,
        "isaProductsChangeUnderReview" -> true
      )
    }

    "return 503 when ETMP is unavailable even if the upstream error reports as 502" in {
      val error = UpstreamErrorResponse("ETMP is unavailable", SERVICE_UNAVAILABLE, BAD_GATEWAY)
      when(mockEtmpConnector.getRegistrationDetails(eqTo(testZref))(any))
        .thenReturn(Future.successful(Left(error)))

      val result = btaClientDetails()

      status(result)        shouldBe SERVICE_UNAVAILABLE
      contentAsJson(result) shouldBe Json.obj(
        errorCodeField    -> serviceUnavailableCode,
        errorMessageField -> serviceUnavailableMessage
      )
    }
  }
}

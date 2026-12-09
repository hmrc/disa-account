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

package uk.gov.hmrc.disaaccount.controllers

import com.github.tomakehurst.wiremock.client.WireMock.*
import play.api.http.Status.*
import play.api.libs.json.Json
import play.api.libs.ws.DefaultBodyReadables.readableAsString
import play.api.test.Helpers.await
import uk.gov.hmrc.disaaccount.utils.Constants.*
import uk.gov.hmrc.disaaccount.utils.IntegrationSpecBase

class AgentClientSearchControllerISpec extends IntegrationSpecBase {

  private val token              = "Bearer test-agent-token"
  private val etmpUrl            = s"/etmp/registration/$testZref"
  private val authUrl            = "/auth/authorise"
  private val agentPredicate     =
    s"""{"authorise":[{"affinityGroup":"Agent"},{"enrolment":"$agentEnrolment","identifiers":[],"state":"Activated"}],"retrieve":["mdtpInformation"]}"""
  private val delegatedPredicate =
    s"""{"authorise":[{"enrolment":"$disaEnrolment","identifiers":[{"key":"$zReferenceIdentifier","value":"$testZref"}],"state":"Activated","delegatedAuthRule":"$delegatedAuthRule"}],"retrieve":[]}"""

  private def stubAuth(
    predicate: String,
    response: com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder
  ): Unit =
    stubFor(
      post(urlEqualTo(authUrl))
        .withHeader("Authorization", equalTo(token))
        .withRequestBody(equalToJson(predicate))
        .willReturn(response)
    )

  private def stubAgent(): Unit =
    stubAuth(agentPredicate, okJson("""{"mdtpInformation":{"deviceId":"test-device","sessionId":"test-session"}}"""))

  private def rejectAuth(predicate: String, reason: String): Unit =
    stubAuth(
      predicate,
      aResponse().withStatus(UNAUTHORIZED).withHeader("WWW-Authenticate", s"""MDTP detail="$reason"""")
    )

  private def stubRegistration(
    companyName: Option[String] = Some("Example ISA Manager Ltd"),
    reference: String = testZref
  ): Unit =
    stubFor(
      get(urlEqualTo(s"/etmp/registration/$reference")).willReturn(
        okJson(
          Json
            .obj(
              "groupId"              -> "test-org-group",
              "businessVerification" -> Json.obj("companyName" -> companyName, "ctUtr" -> "1234567890"),
              "organisationDetails"  -> Json.obj("tradingName" -> "Example Trading")
            )
            .toString()
        )
      )
    )

  private def search(reference: String = testZref) =
    await(
      ws.url(s"http://localhost:$port/disa-account/agents/clients/$reference")
        .withHttpHeaders("Authorization" -> token)
        .get()
    )

  "Agent client search" should {

    "require Agent affinity and the active Agent Services enrolment before calling ETMP" in {
      Seq("UnsupportedAffinityGroup", "InsufficientEnrolments").foreach { reason =>
        rejectAuth(agentPredicate, reason)
        search().status shouldBe FORBIDDEN
      }
      verify(0, getRequestedFor(urlEqualTo(etmpUrl)))
    }

    "reject an invalid reference before calling ETMP or checking delegation" in {
      stubAgent()

      search("Z12").status shouldBe BAD_REQUEST
      verify(0, getRequestedFor(urlPathMatching("/etmp/registration/.*")))
      verify(0, postRequestedFor(urlEqualTo(authUrl)).withRequestBody(equalToJson(delegatedPredicate)))
    }

    "return only the company name after verifying delegation for the requested reference" in {
      stubAgent()
      stubRegistration()
      stubAuth(delegatedPredicate, okJson("{}"))

      val response = search()
      response.status shouldBe OK
      response.json   shouldBe Json.obj("outcome" -> "matched", "companyName" -> "Example ISA Manager Ltd")
      verify(1, getRequestedFor(urlEqualTo(etmpUrl)))
      verify(1, postRequestedFor(urlEqualTo(authUrl)).withRequestBody(equalToJson(delegatedPredicate)))
    }

    "look up and check delegation for a six-digit reference" in {
      val reference = "Z012345"
      stubAgent()
      stubRegistration(reference = reference)
      stubAuth(delegatedPredicate.replace(testZref, reference), okJson("{}"))

      val response = search(reference)
      response.status shouldBe OK
      response.json   shouldBe Json.obj("outcome" -> "matched", "companyName" -> "Example ISA Manager Ltd")
    }

    "return only the company name when Auth denies delegation" in {
      stubAgent()
      stubRegistration()
      rejectAuth(delegatedPredicate, "InsufficientEnrolments")

      val response = search()
      response.status shouldBe OK
      response.json   shouldBe Json.obj("outcome" -> "notAuthorised", "companyName" -> "Example ISA Manager Ltd")
    }

    "return a lookup error when a delegated client has a trading name but no company name" in {
      stubAgent()
      stubRegistration(companyName = None)
      stubAuth(delegatedPredicate, okJson("{}"))

      val response = search()
      response.status shouldBe INTERNAL_SERVER_ERROR
      response.json   shouldBe Json.obj("code" -> internalServerErrorCode, "message" -> internalServerErrorMessage)
    }

    "return a generic denial when the company name is missing" in {
      stubAgent()
      stubRegistration(companyName = None)
      rejectAuth(delegatedPredicate, "InsufficientEnrolments")

      val response = search()
      response.status shouldBe OK
      response.json   shouldBe Json.obj("outcome" -> "notAuthorised")
    }

    "return a generic not-enrolled outcome for an ETMP 404" in {
      stubAgent()
      stubFor(get(urlEqualTo(etmpUrl)).willReturn(aResponse().withStatus(NOT_FOUND)))

      val response = search()
      response.status shouldBe OK
      response.json   shouldBe Json.obj("outcome" -> "notEnrolled")
      verify(0, postRequestedFor(urlEqualTo(authUrl)).withRequestBody(equalToJson(delegatedPredicate)))
    }

    "return 401 without registration details if the session expires during delegated Auth" in {
      stubAgent()
      stubRegistration()
      rejectAuth(delegatedPredicate, "BearerTokenExpired")

      val response = search()
      response.status       shouldBe UNAUTHORIZED
      response.body[String] shouldBe ""
    }

    "keep ETMP failures distinct from a not-enrolled outcome" in {
      stubAgent()
      stubFor(get(urlEqualTo(etmpUrl)).willReturn(aResponse().withStatus(SERVICE_UNAVAILABLE)))

      val response = search()
      response.status shouldBe SERVICE_UNAVAILABLE
      response.json   shouldBe Json.obj("code" -> serviceUnavailableCode, "message" -> serviceUnavailableMessage)
    }
  }
}

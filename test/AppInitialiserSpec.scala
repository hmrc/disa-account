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

import org.apache.pekko.Done
import org.mockito.ArgumentMatchers.{any, eq as eqTo}
import org.mockito.Mockito.{verify, when}
import play.api.Logger
import play.api.inject.bind
import play.api.inject.guice.GuiceApplicationBuilder
import play.api.test.Helpers.{OK, running}
import uk.gov.hmrc.disaaccount.AppInitialiser
import uk.gov.hmrc.disaaccount.config.*
import uk.gov.hmrc.http.*
import uk.gov.hmrc.http.client.HttpClientV2
import uk.gov.hmrc.play.bootstrap.tools.LogCapturing
import utils.UnitSpecBase

import scala.concurrent.Future

class AppInitialiserSpec extends UnitSpecBase with LogCapturing {
  private def initialiser(result: Future[Done]) = new InternalAuthTokenInitialiser {
    override protected def initialise(): Future[Done] = result
  }

  "AppInitialiser" should {
    "complete eagerly using the no-op binding without contacting internal-auth" in {
      inject[InternalAuthTokenInitialiser]           shouldBe a[NoOpInternalAuthTokenInitialiser]
      inject[AppInitialiser].initialised.futureValue shouldBe Done
    }

    "check the configured token eagerly when initialisation is enabled" in {
      val token    = "startup-test-token"
      val authPort = 18470
      val tokenUrl = url"http://localhost:$authPort/test-only/token"
      when(mockHttpClient.get(eqTo(tokenUrl))(any[HeaderCarrier])).thenReturn(mockRequestBuilder)
      when(mockRequestBuilder.setHeader("Authorization" -> token)).thenReturn(mockRequestBuilder)
      when(mockRequestBuilder.execute[HttpResponse](any(), any())).thenReturn(Future.successful(HttpResponse(OK)))

      val startupApp = GuiceApplicationBuilder()
        .configure(
          "create-internal-auth-token-on-start"      -> true,
          "microservice.services.internal-auth.port" -> authPort,
          "internal-auth.local-client-token"         -> token
        )
        .overrides(bind[HttpClientV2].toInstance(mockHttpClient))
        .build()

      running(startupApp) {
        verify(mockHttpClient).get(eqTo(tokenUrl))(any[HeaderCarrier])
        verify(mockRequestBuilder).setHeader("Authorization" -> token)
      }
    }

    "log successful initialisation" in
      withCaptureOfLoggingFrom(Logger(classOf[AppInitialiser])) { events =>
        new AppInitialiser(initialiser(Future.successful(Done))).initialised.futureValue shouldBe Done
        events.exists(_.getMessage.contains("initialiser completed"))                    shouldBe true
      }
    "log and propagate initialisation failure" in {
      val error = new RuntimeException("auth unavailable")
      withCaptureOfLoggingFrom(Logger(classOf[AppInitialiser])) { events =>
        intercept[RuntimeException](new AppInitialiser(initialiser(Future.failed(error)))) shouldBe error
        events.exists(_.getMessage.contains("initialiser failed"))                         shouldBe true
      }
    }
  }
}

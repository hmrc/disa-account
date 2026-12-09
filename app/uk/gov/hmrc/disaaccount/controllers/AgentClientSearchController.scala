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

import play.api.Logging
import play.api.libs.json.Json
import play.api.mvc.{Action, AnyContent, ControllerComponents, Result}
import uk.gov.hmrc.disaaccount.connectors.EtmpConnector
import uk.gov.hmrc.disaaccount.controllers.actions.{AgentAuthAction, AgentDelegatedEnrolmentAuthoriser}
import uk.gov.hmrc.disaaccount.models.ErrorResponse
import uk.gov.hmrc.disaaccount.utils.Constants.*
import uk.gov.hmrc.disaaccount.validators.ZReferenceValidator
import uk.gov.hmrc.play.bootstrap.backend.controller.BackendController

import javax.inject.Inject
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

class AgentClientSearchController @Inject() (
  cc: ControllerComponents,
  agentAuth: AgentAuthAction,
  delegatedAuth: AgentDelegatedEnrolmentAuthoriser,
  etmp: EtmpConnector
)(implicit ec: ExecutionContext)
    extends BackendController(cc)
    with Logging {

  def search(zReference: String): Action[AnyContent] = agentAuth.async { implicit request =>
    if (!ZReferenceValidator.isValid(zReference))
      Future.successful(
        BadRequest(Json.toJson(ErrorResponse(invalidZReferenceFormatCode, invalidZReferenceFormatMessage)))
      )
    else
      etmp
        .getRegistrationDetails(zReference)
        .flatMap {
          case Left(error) if error.statusCode == NOT_FOUND           =>
            Future.successful(Ok(Json.obj("outcome" -> "notEnrolled")))
          case Left(error) if error.statusCode == SERVICE_UNAVAILABLE =>
            Future.successful(
              ServiceUnavailable(Json.toJson(ErrorResponse(serviceUnavailableCode, serviceUnavailableMessage)))
            )
          case Left(error)                                            =>
            logger.error(s"Agent client registration lookup failed with status ${error.statusCode}")
            Future.successful(lookupError)
          case Right(details)                                         =>
            val tradingName = details.organisationDetails.flatMap(_.tradingName).map(_.trim).filter(_.nonEmpty)

            delegatedAuth.authorise(request, zReference).map {
              case Some(denial) if denial.header.status == FORBIDDEN =>
                val outcome = Json.obj("outcome" -> "notAuthorised")
                Ok(tradingName.fold(outcome)(name => outcome ++ Json.obj("tradingName" -> name)))
              case Some(rejection)                                   => rejection
              case None                                              =>
                val companyName = details.businessVerification.flatMap(_.companyName).map(_.trim).filter(_.nonEmpty)
                companyName.orElse(tradingName) match {
                  case Some(name) => Ok(Json.obj("outcome" -> "matched", "companyName" -> name))
                  case None       =>
                    logger.error("ETMP returned agent client registration details without a name")
                    lookupError
                }
            }
        }
        .recover { case NonFatal(error) =>
          logger.error(s"Agent client search failed with ${error.getClass.getSimpleName}")
          lookupError
        }
  }

  private def lookupError: Result =
    InternalServerError(Json.toJson(ErrorResponse(internalServerErrorCode, internalServerErrorMessage)))
}
